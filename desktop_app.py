"""나의 플래너 — Windows 데스크톱 앱.

번들된 index.html을 로컬 HTTP 서버로 띄워 Edge WebView2 창에서 실행합니다.
포트를 고정해 localStorage(자동 저장·동기화 설정)가 다음 실행에도 유지됩니다.

백업 저장: 웹 화면의 '백업 저장'은 브라우저 내려받기가 막혀 있어서,
pywebview js_api(save_backup)로 실제 파일을 씁니다. 저장 위치를 고르는 창이
뜨고, 그 창을 띄울 수 없으면 Downloads 폴더에 저장한 뒤 실제 경로를 돌려줍니다.
"""

import functools
import http.server
import json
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


def downloads_dir():
    """사용자의 내려받기(Downloads) 폴더. 없으면 홈 폴더."""
    home = os.path.expanduser("~")
    for name in ("Downloads", "다운로드"):
        path = os.path.join(home, name)
        if os.path.isdir(path):
            return path
    return home


def unique_path(directory, filename):
    """같은 이름의 파일이 있으면 '이름 (2).json'처럼 번호를 붙인다."""
    base, ext = os.path.splitext(filename)
    path = os.path.join(directory, filename)
    n = 2
    while os.path.exists(path):
        path = os.path.join(directory, "%s (%d)%s" % (base, n, ext))
        n += 1
    return path


class QuietHandler(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *args):
        pass


class PlannerApi:
    """index.html이 window.pywebview.api.* 로 부르는 다리."""

    def __init__(self):
        self.window = None

    def _ask_path(self, filename):
        """저장 위치 선택 창. 취소면 None, 창을 못 띄우면 False."""
        win = self.window
        if win is None:
            windows = getattr(webview, "windows", None) or []
            win = windows[0] if windows else None
        if win is None:
            return False
        try:
            result = win.create_file_dialog(
                webview.SAVE_DIALOG,
                directory=downloads_dir(),
                save_filename=filename,
            )
        except Exception:
            return False
        if result is None:
            return None
        if isinstance(result, (list, tuple)):
            return str(result[0]) if result else None
        text = str(result).strip()
        return text or None

    def save_backup(self, filename, content):
        """백업 JSON을 실제 파일로 저장하고 { ok, path } 를 돌려준다."""
        name = os.path.basename(str(filename or "").strip()) or "planner_backup.json"
        if not name.lower().endswith(".json"):
            name += ".json"
        try:
            text = content if isinstance(content, str) else json.dumps(content, ensure_ascii=False)
        except Exception as exc:
            return {"ok": False, "error": str(exc)}

        chosen = self._ask_path(name)
        if chosen is None:
            return {"ok": False, "canceled": True, "error": "저장을 취소했어요"}
        if chosen is False:
            target = unique_path(downloads_dir(), name)
        else:
            target = chosen
            if os.path.isdir(target):
                target = os.path.join(target, name)

        try:
            parent = os.path.dirname(target)
            if parent and not os.path.isdir(parent):
                os.makedirs(parent, exist_ok=True)
            with open(target, "w", encoding="utf-8") as fp:
                fp.write(text)
        except Exception as exc:
            return {"ok": False, "error": str(exc)}
        return {"ok": True, "path": target}

    def platform(self):
        return "windows"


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

    api = PlannerApi()
    window = webview.create_window(
        APP_TITLE,
        f"http://127.0.0.1:{port}/index.html",
        width=1180,
        height=860,
        min_size=(880, 620),
        js_api=api,
    )
    api.window = window
    webview.start(private_mode=False, storage_path=storage)


if __name__ == "__main__":
    main()
