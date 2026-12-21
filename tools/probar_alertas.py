"""Prueba en tu PC cómo se leen tus alertas de Gmail, sin publicar nada.

Uso (con las mismas variables que el escáner, p. ej. en PowerShell):
    $env:GMAIL_CLIENT_ID="..."; $env:GMAIL_CLIENT_SECRET="..."; $env:GMAIL_REFRESH_TOKEN="..."
    python tools/probar_alertas.py [días]

Muestra por pantalla los anuncios encontrados en cada alerta. Útil para comprobar que un portal
se entiende bien; si alguno sale vacío, guarda el correo como .eml y pásaselo a Claude para ajustarlo.
Con --eml carpeta analiza ficheros .eml guardados en vez de leer Gmail."""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "scanner"))

from pisos import emails  # noqa: E402


def main():
    args = sys.argv[1:]
    resolver = emails.LinkResolver()
    if args[:1] == ["--eml"]:
        folder = args[1]
        raws = [open(os.path.join(folder, f), "rb").read() for f in sorted(os.listdir(folder)) if f.endswith(".eml")]
    else:
        raws = emails.fetch_raw_emails(int(args[0]) if args else 7)
    print(f"{len(raws)} correos")
    total = 0
    for i, raw in enumerate(raws, 1):
        recs = emails.parse_email(raw, resolver)
        total += len(recs)
        print(f"\n— correo {i}: {len(recs)} anuncios")
        for r in recs:
            print(f"   [{r['srcName']}] {r.get('price')} € · {r.get('rooms')} hab · {r.get('area')} m² · {r.get('title')}")
            print(f"      {r['url']}")
    print(f"\nTotal: {total} anuncios")


if __name__ == "__main__":
    main()
