"""Conecta el escáner con tu Gmail en modo SOLO LECTURA y guarda los secretos en GitHub.

Uso (en tu PC):
    python tools/gmail_auth.py

Antes necesitas un "ID de cliente OAuth" de tipo "Aplicación de escritorio" (ver README, paso 2).
El script abre el navegador para que des permiso, recibe el código en http://127.0.0.1:8765 y
obtiene un refresh token. Después, si tienes la CLI de GitHub (gh) instalada, guarda los tres
secretos en el repositorio. Nada de esto se imprime ni se envía a ningún otro sitio."""
from __future__ import annotations

import base64
import getpass
import hashlib
import http.server
import secrets
import shutil
import subprocess
import sys
import threading
import urllib.parse
import webbrowser

import requests

REPO = "Garcy99/pisos-segovia"
PORT = 8765
REDIRECT = f"http://127.0.0.1:{PORT}/"
SCOPE = "https://www.googleapis.com/auth/gmail.readonly"


def main():
    print("Pega los datos del cliente OAuth (Google Cloud > APIs y servicios > Credenciales).")
    client_id = input("ID de cliente: ").strip()
    client_secret = getpass.getpass("Secreto del cliente (no se muestra): ").strip()
    if not client_id or not client_secret:
        sys.exit("Faltan datos.")

    verifier = base64.urlsafe_b64encode(secrets.token_bytes(48)).rstrip(b"=").decode()
    challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
    state = secrets.token_urlsafe(16)
    url = "https://accounts.google.com/o/oauth2/v2/auth?" + urllib.parse.urlencode({
        "client_id": client_id, "redirect_uri": REDIRECT, "response_type": "code", "scope": SCOPE,
        "access_type": "offline", "prompt": "consent", "state": state,
        "code_challenge": challenge, "code_challenge_method": "S256",
    })

    result: dict = {}

    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            q = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
            if q.get("state", [""])[0] == state:
                result["code"] = q.get("code", [None])[0]
                result["error"] = q.get("error", [None])[0]
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.end_headers()
            ok = result.get("code")
            self.wfile.write(("<h2>Listo, ya puedes cerrar esta pestaña.</h2>" if ok else
                              "<h2>No se concedió el permiso.</h2>").encode())

        def log_message(self, *a):
            pass

    srv = http.server.HTTPServer(("127.0.0.1", PORT), Handler)
    t = threading.Thread(target=srv.handle_request, daemon=True)
    t.start()
    print("\nSe abrirá el navegador. Elige tu cuenta de Gmail y acepta el permiso de solo lectura.")
    print("Si Google avisa de que la app no está verificada: Configuración avanzada > Ir a … (no seguro).")
    print("Es tu propia app; el aviso sale porque no la has enviado a revisión de Google.\n")
    webbrowser.open(url)
    t.join(timeout=300)
    srv.server_close()
    if not result.get("code"):
        sys.exit(f"No se recibió el código ({result.get('error') or 'tiempo agotado'}).")

    r = requests.post("https://oauth2.googleapis.com/token", data={
        "code": result["code"], "client_id": client_id, "client_secret": client_secret,
        "redirect_uri": REDIRECT, "grant_type": "authorization_code", "code_verifier": verifier,
    }, timeout=30)
    if r.status_code != 200 or "refresh_token" not in r.json():
        sys.exit(f"Google no devolvió el refresh token (HTTP {r.status_code}).")
    refresh = r.json()["refresh_token"]
    print("Permiso concedido.")

    secrets_ = {"GMAIL_CLIENT_ID": client_id, "GMAIL_CLIENT_SECRET": client_secret, "GMAIL_REFRESH_TOKEN": refresh}
    if shutil.which("gh") and input(f"¿Guardar los secretos en {REPO} con gh? [S/n] ").strip().lower() in ("", "s", "si", "sí", "y"):
        for k, v in secrets_.items():
            subprocess.run(["gh", "secret", "set", k, "--repo", REPO], input=v.encode(), check=True)
        print("Secretos guardados. El próximo escaneo ya leerá tus alertas.")
    else:
        print("\nGuárdalos a mano en GitHub > Settings > Secrets and variables > Actions:")
        for k, v in secrets_.items():
            print(f"  {k} = {v}")


if __name__ == "__main__":
    main()
