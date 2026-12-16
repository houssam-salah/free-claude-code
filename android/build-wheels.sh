#!/usr/bin/env bash
# Rebuild the Android (arm64-v8a, CPython 3.14) wheels in android/wheels/.
#
# PyPI ships no Android wheels for pydantic-core, jiter, tiktoken or regex, and
# aiohttp 3.13.5 has none either, so they are cross-compiled here against the
# Chaquopy Python runtime from Maven Central.
#
# Requirements: Android NDK (ANDROID_NDK_HOME or $ANDROID_HOME/ndk/<version>),
# rustup with target aarch64-linux-android, python3.14 on PATH, curl, unzip.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT="$HERE/wheels"
WORK="${WORK_DIR:-$(mktemp -d)}"
API=24
PY=3.14
CHAQUOPY_TARGET=3.14.8-0

PYDANTIC_CORE=2.46.3
JITER=0.13.0
TIKTOKEN=0.12.0
REGEX=2026.1.15
AIOHTTP=3.13.5

NDK="${ANDROID_NDK_HOME:-$(ls -d "${ANDROID_HOME:?set ANDROID_HOME or ANDROID_NDK_HOME}"/ndk/* | sort -V | tail -1)}"
TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
CC="$TC/bin/aarch64-linux-android${API}-clang"
SUFFIX="cpython-314-aarch64-linux-android.so"

echo "Work dir: $WORK"
mkdir -p "$OUT" "$WORK/src"

# --- Host tooling -----------------------------------------------------------
python$PY -m venv "$WORK/venv"
VENV_PY="$WORK/venv/bin/python"
"$VENV_PY" -m pip install -q -U pip wheel maturin

# --- Android CPython headers and libpython (Chaquopy runtime) ----------------
TARGET_ZIP="$WORK/target.zip"
curl -sSfLo "$TARGET_ZIP" \
  "https://repo1.maven.org/maven2/com/chaquo/python/target/$CHAQUOPY_TARGET/target-$CHAQUOPY_TARGET-arm64-v8a.zip"
unzip -q -o "$TARGET_ZIP" -d "$WORK/target"
PYINC="$WORK/target/include/python$PY"
PYLIB="$WORK/target/jniLibs/arm64-v8a"

# maturin reads target ABI facts from a _sysconfigdata file; Chaquopy ships none.
CROSS="$WORK/crosslib"
mkdir -p "$CROSS"
ln -sf "$PYLIB/libpython$PY.so" "$CROSS/"
cat > "$CROSS/_sysconfigdata__android_aarch64-linux-android.py" <<EOF
build_time_vars = {
    "ABIFLAGS": "",
    "EXT_SUFFIX": ".$SUFFIX",
    "SOABI": "cpython-314-aarch64-linux-android",
    "MULTIARCH": "aarch64-linux-android",
    "MACHDEP": "android",
    "VERSION": "$PY",
    "LDVERSION": "$PY",
    "LIBDIR": "$CROSS",
    "Py_ENABLE_SHARED": 1,
    "Py_DEBUG": 0,
    "Py_GIL_DISABLED": 0,
    "SIZEOF_VOID_P": 8,
    "SHLIB_SUFFIX": ".so",
    "ANDROID_API_LEVEL": $API,
}
EOF
cat > "$WORK/pyo3.cfg" <<EOF
implementation=CPython
version=$PY
shared=true
abi3=false
lib_name=python$PY
lib_dir=$CROSS
pointer_width=64
build_flags=
suppress_build_script_link_lines=false
EOF

export CC_aarch64_linux_android="$CC"
export AR_aarch64_linux_android="$TC/bin/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CC"
export PYO3_CROSS=1 PYO3_CROSS_PYTHON_VERSION=$PY PYO3_CROSS_LIB_DIR="$CROSS"

fetch_sdist() {
  "$VENV_PY" -m pip download -q --no-deps --no-binary=:all: -d "$WORK/src" "$1==$2"
}

# --- pydantic-core, jiter (maturin) -----------------------------------------
fetch_sdist pydantic-core "$PYDANTIC_CORE"
tar xzf "$WORK/src/pydantic_core-$PYDANTIC_CORE.tar.gz" -C "$WORK/src"
(cd "$WORK/src/pydantic_core-$PYDANTIC_CORE" &&
  "$WORK/venv/bin/maturin" build --release --target aarch64-linux-android -i "python$PY" -o "$OUT")

fetch_sdist jiter "$JITER"
tar xzf "$WORK/src/jiter-$JITER.tar.gz" -C "$WORK/src"
(cd "$WORK/src/jiter-$JITER" &&
  "$WORK/venv/bin/maturin" build --release --target aarch64-linux-android -i "python$PY" \
    -m crates/jiter-python/Cargo.toml -o "$OUT")

# --- tiktoken (setuptools-rust: build the cdylib with cargo, then pack) -------
fetch_sdist tiktoken "$TIKTOKEN"
tar xzf "$WORK/src/tiktoken-$TIKTOKEN.tar.gz" -C "$WORK/src"
(cd "$WORK/src/tiktoken-$TIKTOKEN" &&
  PYO3_CONFIG_FILE="$WORK/pyo3.cfg" cargo build --release --features python --target aarch64-linux-android &&
  "$VENV_PY" "$HERE/packwheel.py" . tiktoken "$TIKTOKEN" "$OUT" tiktoken tiktoken_ext -- \
    "target/aarch64-linux-android/release/libtiktoken.so:tiktoken/_tiktoken.$SUFFIX")

# --- regex (plain C extension) ----------------------------------------------
fetch_sdist regex "$REGEX"
tar xzf "$WORK/src/regex-$REGEX.tar.gz" -C "$WORK/src"
(cd "$WORK/src/regex-$REGEX" &&
  "$CC" -O2 -fPIC -shared -I"$PYINC" src/_regex.c src/_regex_unicode.c \
    -L"$PYLIB" -lpython$PY -o "_regex.$SUFFIX" &&
  "$VENV_PY" "$HERE/packwheel.py" . regex "$REGEX" "$OUT" regex -- "_regex.$SUFFIX:regex/_regex.$SUFFIX")

# --- aiohttp (pure-Python build; C speedups are optional) --------------------
fetch_sdist aiohttp "$AIOHTTP"
AIOHTTP_NO_EXTENSIONS=1 "$VENV_PY" -m pip wheel -q --no-deps --no-binary aiohttp -w "$OUT" \
  "$WORK/src/aiohttp-$AIOHTTP.tar.gz"

echo "Wheels written to $OUT:"
ls -1 "$OUT"
