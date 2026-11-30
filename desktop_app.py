"""나의 플래너 — Windows 데스크톱 앱.

번들된 index.html을 로컬 HTTP 서버로 띄워 Edge WebView2 창에서 실행합니다.
포트를 고정해 localStorage(자동 저장·동기화 설정)가 다음 실행에도 유지됩니다.
"""

import functools
import http.server
import os
import socketserver
import sys
import threading

import webview

APP_TITLE = "나의 플래너"
PORT_CANDIDATES = range(8477, 8491)


def base_dir():
    """PyInstaller(onefile) 실행과 소스 실행 모두에서 index.html 위치를 찾습니다."""
    return getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))


class QuietHandler(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *args):
        pass


def main():
    directory = base_dir()
    handler = functools.partial(QuietHandler, directory=directory)

    port = None
    for candidate in PORT_CANDIDATES:
        try:
            httpd = socketserver.TCPServer(("127.0.0.1", candidate), handler)
        except OSError:
            continue
        threading.Thread(target=httpd.serve_forever, daemon=True).start()
        port = candidate
        break

    if port is None:
        raise RuntimeError("사용 가능한 포트를 찾지 못했습니다.")

    storage = os.path.join(os.environ.get("LOCALAPPDATA", os.path.expanduser("~")), "MyPlanner")
    os.makedirs(storage, exist_ok=True)

    webview.create_window(
        APP_TITLE,
        f"http://127.0.0.1:{port}/index.html",
        width=1180,
        height=860,
        min_size=(880, 620),
    )
    webview.start(private_mode=False, storage_path=storage)


if __name__ == "__main__":
    main()
