"""Android bridge: run the free-claude-code proxy inside the app process.

The Kotlin foreground service calls :func:`run` on a background thread (it blocks
until the server exits) and :func:`stop` from any thread to request shutdown.
"""

from __future__ import annotations

import os
import threading
from pathlib import Path

import uvicorn

_lock = threading.Lock()
_server: uvicorn.Server | None = None
# A stop that arrives while run() is still importing/configuring is kept here
# and applied as soon as the server object exists.
_stop_pending = False


def _prepare_environment(files_dir: Path, env_file: Path) -> None:
    """Point settings, logs and caches at app-private storage."""
    os.chdir(files_dir)
    os.environ["FCC_ENV_FILE"] = str(env_file)
    os.environ["TIKTOKEN_CACHE_DIR"] = str(files_dir / "tiktoken_cache")
    # The Discord/Telegram bots drive the `claude` CLI as a subprocess, which an
    # Android app cannot run. Process env overrides .env in pydantic-settings.
    os.environ["MESSAGING_PLATFORM"] = "none"
    os.environ["LOG_FILE"] = str(files_dir / "server.log")


def run(files_dir: str, env_file: str) -> None:
    """Start the proxy and block until it stops.

    Raises whatever startup raises (bad config, port in use, no network for the
    first tokenizer download) so the service can show it to the user.
    """
    global _server, _stop_pending

    with _lock:
        _stop_pending = False
    _prepare_environment(Path(files_dir), Path(env_file))

    from config.settings import get_settings

    # Settings are cached per process; a restart must re-read the edited .env.
    get_settings.cache_clear()
    settings = get_settings()

    from api.app import create_app

    config = uvicorn.Config(
        create_app(),
        host=settings.host,
        port=settings.port,
        log_level="info",
        timeout_graceful_shutdown=5,
    )
    server = uvicorn.Server(config)
    with _lock:
        _server = server
        if _stop_pending:
            server.should_exit = True
    try:
        server.run()
    finally:
        with _lock:
            _server = None


def stop() -> None:
    """Ask the server to shut down gracefully, including one still starting up."""
    global _stop_pending

    with _lock:
        if _server is not None:
            _server.should_exit = True
        else:
            _stop_pending = True


def is_started() -> bool:
    """Return whether the server has bound its socket and is serving."""
    with _lock:
        return _server is not None and _server.started
