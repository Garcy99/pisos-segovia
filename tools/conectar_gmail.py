"""Conecta el escáner con las alertas de tu Gmail usando una contraseña de aplicación (la vía rápida).

    .venv\\Scripts\\python tools\\conectar_gmail.py

Necesitas la verificación en dos pasos y una contraseña de aplicación creada en
https://myaccount.google.com/apppasswords. El script la pide sin mostrarla, comprueba que funciona y
que existe la etiqueta, y la guarda como secreto cifrado de GitHub. No la escribe en ningún archivo.

Aviso: una contraseña de aplicación da acceso a TODO el correo de la cuenta. El escáner solo abre la
etiqueta indicada y en modo lectura, pero si prefieres un permiso de solo lectura usa gmail_auth.py.
Puedes revocarla cuando quieras en esa misma página de Google."""
import getpass
import imaplib
import shutil
import subprocess
import sys

REPO = "Garcy99/pisos-segovia"


def main():
    user = input("Tu dirección de Gmail: ").strip()
    pw = getpass.getpass("Contraseña de aplicación (16 letras, no se muestra): ").replace(" ", "")
    label = input("Etiqueta de las alertas [Pisos]: ").strip() or "Pisos"
    try:
        m = imaplib.IMAP4_SSL("imap.gmail.com", timeout=20)
        m.login(user, pw)
    except imaplib.IMAP4.error:
        sys.exit("Gmail ha rechazado los datos. Revisa la dirección y que sea una contraseña de APLICACIÓN.")
    except OSError as e:
        sys.exit(f"No se pudo conectar con Gmail: {e}")
    typ, data = m.select(f'"{label}"', readonly=True)
    m.logout()
    if typ != "OK":
        sys.exit(f"La cuenta funciona, pero no existe la etiqueta «{label}». Créala en Gmail y vuelve a probar.")
    print(f"Conexión correcta: la etiqueta «{label}» tiene {int(data[0])} correos.")
    if not shutil.which("gh"):
        sys.exit("Falta la herramienta gh de GitHub para guardar los secretos.")
    if input(f"¿Guardar los datos cifrados en {REPO} y lanzar un escaneo? [S/n] ").strip().lower() not in ("", "s", "si", "sí"):
        return
    for k, v in {"GMAIL_USER": user, "GMAIL_APP_PASSWORD": pw}.items():
        subprocess.run(["gh", "secret", "set", k, "--repo", REPO], input=v.encode(), check=True)
    subprocess.run(["gh", "variable", "set", "GMAIL_LABEL", "--repo", REPO, "--body", label], check=True)
    subprocess.run(["gh", "workflow", "run", "scan.yml", "--repo", REPO], check=True)
    print("Listo. En unos 6 minutos la app mostrará los anuncios de tus alertas.")


if __name__ == "__main__":
    main()
