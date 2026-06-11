from flask import Flask, Response
import subprocess
import threading
import time
import os

app = Flask(__name__)

WIDTH = 640
HEIGHT = 360
FPS = 15
PORT = 8000

LATEST_FRAME_FILE = "/tmp/main_drone_latest.jpg"

latest_jpeg = None
frame_lock = threading.Lock()


def save_latest_frame(jpg: bytes):
    try:
        tmp_path = LATEST_FRAME_FILE + ".tmp"

        with open(tmp_path, "wb") as f:
            f.write(jpg)

        os.replace(tmp_path, LATEST_FRAME_FILE)

    except Exception as e:
        print(f"[FRAME SAVE ERROR] {e}", flush=True)


def camera_capture_loop():
    global latest_jpeg

    cmd = [
        "rpicam-vid",
        "-t", "0",
        "--nopreview",
        "--width", str(WIDTH),
        "--height", str(HEIGHT),
        "--framerate", str(FPS),
        "--codec", "mjpeg",
        "-o", "-"
    ]

    while True:
        process = None

        try:
            print("[CAM] Starting raw MJPEG camera stream", flush=True)

            process = subprocess.Popen(
                cmd,
                stdout=subprocess.PIPE,
                stderr=subprocess.DEVNULL,
                bufsize=0
            )

            buffer = b""

            while True:
                chunk = process.stdout.read(4096)

                if not chunk:
                    print("[CAM] No camera chunk. Restarting.", flush=True)
                    break

                buffer += chunk

                start = buffer.find(b"\xff\xd8")
                end = buffer.find(b"\xff\xd9")

                if start != -1 and end != -1 and end > start:
                    jpg = buffer[start:end + 2]
                    buffer = buffer[end + 2:]

                    with frame_lock:
                        latest_jpeg = jpg

                    save_latest_frame(jpg)

        except Exception as e:
            print(f"[CAM ERROR] {e}", flush=True)
            time.sleep(1)

        finally:
            if process is not None:
                try:
                    process.kill()
                except Exception:
                    pass

            print("[CAM] Restarting camera in 1 second", flush=True)
            time.sleep(1)


@app.route("/")
def index():
    return """
    <html>
    <head>
        <title>Main Drone Camera</title>
    </head>
    <body style="background:#111;color:white;font-family:Arial;">
        <h2>Main Drone Raw Camera</h2>
        <p>Stream URL: /stream.mjpg</p>
        <p>Tracking is handled by Galaxy Pad app.</p>
        <img src="/stream.mjpg" width="640" height="360">
    </body>
    </html>
    """


@app.route("/stream.mjpg")
def stream():
    def generate():
        while True:
            with frame_lock:
                jpg = latest_jpeg

            if jpg is None:
                time.sleep(0.05)
                continue

            yield (
                b"--frame\r\n"
                b"Content-Type: image/jpeg\r\n\r\n" +
                jpg +
                b"\r\n"
            )

            time.sleep(1.0 / FPS)

    return Response(
        generate(),
        mimetype="multipart/x-mixed-replace; boundary=frame"
    )


if __name__ == "__main__":
    print("===================================", flush=True)
    print(" Main Drone Raw MJPEG Server", flush=True)
    print("===================================", flush=True)
    print(f"Stream: http://192.168.4.1:{PORT}/stream.mjpg", flush=True)
    print(f"Latest frame file: {LATEST_FRAME_FILE}", flush=True)
    print("Tracking: Galaxy Pad app", flush=True)
    print("===================================", flush=True)

    camera_thread = threading.Thread(
        target=camera_capture_loop,
        daemon=True
    )
    camera_thread.start()

    app.run(
        host="0.0.0.0",
        port=PORT,
        debug=False,
        threaded=True
    )