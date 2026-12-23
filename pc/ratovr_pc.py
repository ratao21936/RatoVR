"""RatoVR PC: janela que detecta o celular (adb), transmite o monitor e repassa a pose."""
import os, socket, subprocess, sys, threading, time
import tkinter as tk
from tkinter import ttk

BASE = os.path.dirname(sys.executable if getattr(sys, "frozen", False) else os.path.abspath(__file__))
NOWIN = getattr(subprocess, "CREATE_NO_WINDOW", 0)
LOG = os.path.join(BASE, "RatoVR-PC.log")

def tool(name):
    local = os.path.join(BASE, name + ".exe")
    return local if os.path.exists(local) else name

class App:
    def __init__(self, root):
        self.proc, self.on, self.phone, self.args = None, False, "Procurando celular...", None
        root.title("RatoVR PC"); root.geometry("380x300"); root.protocol("WM_DELETE_WINDOW", self.close)
        self.root = root
        self.status = tk.Label(root, font=("Segoe UI", 12)); self.status.pack(pady=8)
        self.monitor = self.combo("Monitor do headset", ["0", "1", "2", "3"], "0")
        self.quality = self.combo("Qualidade", ["1280x720", "1920x1080"], "1280x720")
        self.wifi = tk.BooleanVar()
        tk.Checkbutton(root, text="Permitir Wi-Fi (só em rede confiável)", variable=self.wifi).pack(pady=6)
        self.button = tk.Button(root, text="Iniciar", width=20, command=self.toggle); self.button.pack(pady=8)
        self.bind = None
        threading.Thread(target=self.watch_adb, daemon=True).start()
        self.refresh()

    def combo(self, label, values, value):
        tk.Label(self.root, text=label).pack()
        box = ttk.Combobox(self.root, values=values, state="readonly"); box.set(value); box.pack()
        return box

    def refresh(self):
        video = "transmitindo" if self.on else "parado"
        self.status.config(text=f"{self.phone}\nVídeo: {video}")
        self.root.after(500, self.refresh)

    def adb(self, *a):
        return subprocess.run([tool("adb"), *a], capture_output=True, text=True, timeout=10, creationflags=NOWIN).stdout

    def watch_adb(self):
        while True:
            try:
                lines = self.adb("devices").splitlines()[1:]
                if any(l.endswith("\tdevice") for l in lines):
                    for p in ("9944", "9945", "9946"):
                        self.adb("reverse", "tcp:" + p, "tcp:" + p)
                    self.phone = "● Celular conectado por USB"
                elif any("unauthorized" in l for l in lines):
                    self.phone = "Aceite a depuração USB no celular"
                else:
                    self.phone = "○ Nenhum celular por USB"
            except Exception as e:
                self.phone = f"Erro no adb: {e}"
            time.sleep(2)

    def serve(self, port, handler):
        srv = socket.create_server((self.bind, port))
        def loop():
            while True:
                conn, _ = srv.accept()
                threading.Thread(target=handler, args=(conn,), daemon=True).start()
        threading.Thread(target=loop, daemon=True).start()

    def hello(self, conn):
        with conn:
            conn.sendall(b"OK")

    def pose(self, conn):
        udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            with conn, conn.makefile("rb") as f:
                while len(packet := f.read(60)) == 60:
                    udp.sendto(packet, ("127.0.0.1", 5556))
        except OSError:
            pass

    def toggle(self):
        if self.on:
            self.on = False
            if self.proc: self.proc.kill()
            self.button.config(text="Iniciar")
            return
        if self.bind is None:
            # a escolha de Wi-Fi vale até fechar o programa
            self.bind = "0.0.0.0" if self.wifi.get() else "127.0.0.1"
            try:
                self.serve(9945, self.pose); self.serve(9946, self.hello)
            except OSError as e:
                self.phone, self.bind = f"Porta ocupada: {e}", None
                return
        w, h = self.quality.get().split("x")
        self.args = [tool("ffmpeg"), "-hide_banner", "-loglevel", "warning",
            "-f", "lavfi", "-i", f"ddagrab=output_idx={self.monitor.get()}:framerate=60,hwdownload,format=bgra",
            "-vf", f"scale={w}:{h}:force_original_aspect_ratio=decrease,pad={w}:{h}:-1:-1,format=yuv420p",
            "-c:v", "libx264", "-preset", "ultrafast", "-tune", "zerolatency", "-g", "30",
            "-b:v", "10M", "-maxrate", "10M", "-bufsize", "1M", "-bsf:v", "h264_metadata=aud=insert",
            "-flush_packets", "1", "-f", "h264", f"tcp://{self.bind}:9944?listen=1"]
        self.on = True
        self.button.config(text="Parar")
        threading.Thread(target=self.stream, daemon=True).start()

    def stream(self):
        args = self.args
        while self.on and args is self.args:
            try:
                if os.path.exists(LOG) and os.path.getsize(LOG) > 1_000_000: os.remove(LOG)
                with open(LOG, "a") as log:
                    log.write(time.strftime("\n--- %H:%M:%S ---\n")); log.flush()
                    self.proc = subprocess.Popen(args, stdout=log, stderr=log, creationflags=NOWIN)
                    self.proc.wait()
            except Exception as e:
                self.phone = f"Erro no ffmpeg: {e}"
            time.sleep(1)

    def close(self):
        self.on = False
        if self.proc: self.proc.kill()
        self.root.destroy()

root = tk.Tk()
App(root)
root.mainloop()
