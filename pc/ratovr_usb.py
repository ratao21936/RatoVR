"""Cabo USB: envia o monitor do headset ao celular e repassa a pose ao driver.
Uso: python ratovr_usb.py [x y largura altura]   (área do monitor; padrão 0 0 1920 1080)
Precisa de adb e ffmpeg no PATH e da depuração USB ligada."""
import socket, subprocess, sys, threading, time

def pose_relay():
    udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    srv = socket.create_server(("127.0.0.1", 9945))
    while True:
        conn, _ = srv.accept()
        try:
            with conn, conn.makefile("rb") as f:
                while len(packet := f.read(60)) == 60:
                    udp.sendto(packet, ("127.0.0.1", 5556))
        except OSError:
            pass

x, y, w, h = (sys.argv[1:] + ["0", "0", "1920", "1080"][len(sys.argv) - 1:])[:4]
threading.Thread(target=pose_relay, daemon=True).start()
ffmpeg = ["ffmpeg", "-loglevel", "error", "-f", "gdigrab", "-framerate", "60", "-offset_x", x, "-offset_y", y,
          "-video_size", f"{w}x{h}", "-i", "desktop", "-vf", "scale=1920:1080,format=yuv420p",
          "-c:v", "libx264", "-preset", "ultrafast", "-tune", "zerolatency", "-g", "30", "-b:v", "20M",
          "-bsf:v", "h264_metadata=aud=insert", "-f", "h264", "tcp://127.0.0.1:9944?listen=1"]
print("RatoVR USB: abra 'Cabo USB' no celular. Ctrl+C para sair.")
while True:
    for port in ("9944", "9945"):
        subprocess.run(["adb", "reverse", f"tcp:{port}", f"tcp:{port}"])
    subprocess.run(ffmpeg)
    time.sleep(1)
