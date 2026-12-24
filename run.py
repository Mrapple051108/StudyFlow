import argparse
import os
import socket
import sys
import threading
import time
import traceback
import webbrowser

import qrcode
import uvicorn

from app import config


def _configure_console() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        try:
            sys.stdout.reconfigure(encoding="utf-8", errors="replace")
        except Exception:
            pass
    if os.name == "nt":
        try:
            import ctypes
            ctypes.windll.kernel32.SetConsoleTitleW("StudyFlow · 智能刷题与资料复习系统")
        except Exception:
            pass


def _wait_and_open_browser(url: str, port: int, timeout_sec: float = 15.0) -> None:
    deadline = time.monotonic() + timeout_sec
    while time.monotonic() < deadline:
        try:
            with socket.create_connection(("127.0.0.1", port), timeout=0.25):
                break
        except OSError:
            time.sleep(0.15)
    try:
        webbrowser.open(url, new=2)
    except Exception:
        pass


def print_startup_banner(host: str, port: int, seeded: list[str], auto_open: bool) -> str:
    lan_ip = config.detect_lan_ip()
    local_url = f"http://127.0.0.1:{port}"
    lan_url = f"http://{lan_ip}:{port}"

    print("=" * 64)
    print("  StudyFlow · 局域网移动端自适应刷题与复习系统")
    print("=" * 64)
    print(f"  运行模式 : {'独立可执行版 (EXE)' if config.IS_FROZEN else 'Python 源码模式'}")
    print(f"  课程目录 : {config.COURSES_DIR}")
    print(f"  数据目录 : {config.DATA_DIR}")
    if seeded:
        print(f"  首次初始化: 已释放内置默认课程 -> {', '.join(seeded)}")
    print("-" * 64)
    print(f"  本机访问 : {local_url}" + ("  (正在自动打开浏览器...)" if auto_open else ""))
    print(f"  局域网   : {lan_url}  (手机连同一 Wi-Fi 扫码直连)")
    print(f"  监听地址 : {host}:{port}")
    print("-" * 64)
    try:
        qr = qrcode.QRCode(border=1)
        qr.add_data(lan_url)
        qr.make(fit=True)
        qr.print_ascii(invert=True)
    except Exception:
        print("  (终端不支持 ASCII 二维码，可在网页右上角点击「扫码」查看高清二维码)")
    print("-" * 64)
    print("  提示：关闭本窗口或按 Ctrl+C 即可停止服务。")
    print("=" * 64, flush=True)
    return local_url


def main() -> None:
    _configure_console()

    # Allow invoking built-in Agent CLI via `StudyFlow.exe cli <subcommand> ...`
    if len(sys.argv) >= 2 and sys.argv[1] in ("cli", "--cli"):
        import cli as studyflow_cli
        sys.argv = [sys.argv[0], *sys.argv[2:]]
        studyflow_cli.main()
        return

    parser = argparse.ArgumentParser(description="Start StudyFlow LAN WebUI server")
    parser.add_argument("--host", default=config.DEFAULT_HOST, help="Bind host (default 0.0.0.0)")
    parser.add_argument("--port", type=int, default=config.DEFAULT_PORT, help="Bind port (default 8000)")
    parser.add_argument("--no-browser", action="store_true", help="Do not auto-open browser on startup")
    parser.add_argument("--reload", action="store_true", help="Enable auto-reload for development")
    args = parser.parse_args()

    try:
        seeded = config.ensure_default_courses()
        port = args.port
        if not args.reload:
            free_port = config.find_available_port(port)
            if free_port != port:
                print(f"[提示] 端口 {port} 已被占用，自动切换至空闲端口 {free_port}", flush=True)
                port = free_port

        auto_open = not args.no_browser
        local_url = print_startup_banner(args.host, port, seeded, auto_open)

        if auto_open:
            threading.Thread(
                target=_wait_and_open_browser,
                args=(local_url, port),
                daemon=True,
            ).start()

        if args.reload and not config.IS_FROZEN:
            uvicorn.run("app.main:app", host=args.host, port=port, reload=True)
        else:
            from app.main import app as fastapi_app
            uvicorn.run(fastapi_app, host=args.host, port=port, log_level="info")
    except KeyboardInterrupt:
        print("\nStudyFlow 服务已停止。")
    except Exception:
        traceback.print_exc()
        if config.IS_FROZEN:
            try:
                input("\n发生异常，按回车键退出...")
            except EOFError:
                pass
        sys.exit(1)


if __name__ == "__main__":
    main()
