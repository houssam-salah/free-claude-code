"""Tests for the Android bridge module that hosts the proxy inside the app."""

from __future__ import annotations

import importlib
import os
import socket
import sys
import threading
import time
import urllib.request
from collections.abc import Iterator
from pathlib import Path
from types import ModuleType

import pytest

BRIDGE_DIR = Path(__file__).resolve().parents[2] / "android/app/src/main/python"
ENV_KEYS = (
    "FCC_ENV_FILE",
    "TIKTOKEN_CACHE_DIR",
    "MESSAGING_PLATFORM",
    "LOG_FILE",
)


@pytest.fixture
def bridge(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> Iterator[ModuleType]:
    """Import a fresh fcc_android with env vars and cwd restored afterwards."""
    monkeypatch.syspath_prepend(str(BRIDGE_DIR))
    for key in ENV_KEYS:
        monkeypatch.delenv(key, raising=False)
    monkeypatch.chdir(tmp_path)
    from config.settings import Settings

    # tests/conftest.py disables env files for isolation; on the phone the bridge
    # sets FCC_ENV_FILE before config.settings is first imported, so it is read.
    monkeypatch.setattr(
        Settings,
        "model_config",
        {**Settings.model_config, "env_file": (tmp_path / ".env",)},
    )
    sys.modules.pop("fcc_android", None)
    module = importlib.import_module("fcc_android")
    yield module
    module.stop()
    sys.modules.pop("fcc_android", None)
    monkeypatch.undo()
    from config.settings import get_settings

    get_settings.cache_clear()


def _free_port() -> int:
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def _write_env(path: Path, port: int) -> Path:
    env = path / ".env"
    env.write_text(
        f'HOST="127.0.0.1"\nPORT={port}\nMESSAGING_PLATFORM="discord"\n'
        'MODEL="llamacpp/test-model"\n',
        encoding="utf-8",
    )
    return env


def _run_in_thread(bridge: ModuleType, files_dir: Path, env: Path) -> threading.Thread:
    thread = threading.Thread(
        target=bridge.run, args=(str(files_dir), str(env)), daemon=True
    )
    thread.start()
    return thread


def _wait_started(bridge: ModuleType, timeout: float = 30.0) -> None:
    deadline = time.monotonic() + timeout
    while not bridge.is_started():
        if time.monotonic() > deadline:
            pytest.fail("proxy did not start in time")
        time.sleep(0.05)


def test_prepare_environment_points_state_at_app_storage(
    bridge: ModuleType, tmp_path: Path
) -> None:
    env = tmp_path / ".env"
    bridge._prepare_environment(tmp_path, env)

    assert Path.cwd() == tmp_path
    assert os.environ["FCC_ENV_FILE"] == str(env)
    assert os.environ["TIKTOKEN_CACHE_DIR"] == str(tmp_path / "tiktoken_cache")
    assert os.environ["LOG_FILE"] == str(tmp_path / "server.log")


def test_prepare_environment_forces_messaging_off(
    bridge: ModuleType, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("MESSAGING_PLATFORM", "telegram")
    bridge._prepare_environment(tmp_path, tmp_path / ".env")
    assert os.environ["MESSAGING_PLATFORM"] == "none"


def test_stop_and_is_started_when_idle(bridge: ModuleType) -> None:
    assert bridge.is_started() is False
    bridge.stop()
    assert bridge._stop_pending is True


def test_run_serves_and_stops_cleanly(bridge: ModuleType, tmp_path: Path) -> None:
    port = _free_port()
    env = _write_env(tmp_path, port)
    thread = _run_in_thread(bridge, tmp_path, env)
    _wait_started(bridge)

    with urllib.request.urlopen(f"http://127.0.0.1:{port}/health") as response:
        assert response.status == 200

    from config.settings import get_settings

    assert get_settings().messaging_platform == "none"
    assert get_settings().port == port

    bridge.stop()
    thread.join(timeout=30)
    assert not thread.is_alive()
    assert bridge.is_started() is False


def test_restart_rereads_env_file(bridge: ModuleType, tmp_path: Path) -> None:
    for _ in range(2):
        port = _free_port()
        env = _write_env(tmp_path, port)
        thread = _run_in_thread(bridge, tmp_path, env)
        _wait_started(bridge)
        with urllib.request.urlopen(f"http://127.0.0.1:{port}/health") as response:
            assert response.status == 200
        bridge.stop()
        thread.join(timeout=30)
        assert not thread.is_alive()


def test_stop_during_startup_is_applied(
    bridge: ModuleType, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A stop that lands after run() began but before the server exists still wins."""
    env = _write_env(tmp_path, _free_port())
    original = bridge._prepare_environment

    def prepare_then_stop(files_dir: Path, env_file: Path) -> None:
        original(files_dir, env_file)
        bridge.stop()

    monkeypatch.setattr(bridge, "_prepare_environment", prepare_then_stop)
    thread = _run_in_thread(bridge, tmp_path, env)
    thread.join(timeout=30)
    assert not thread.is_alive()
    assert bridge.is_started() is False
