#!/bin/zsh
cd "${0:A:h}"
if curl --silent --fail http://127.0.0.1:8765/ | grep -q '<title>PixelLink</title>'; then
  open -a 'Google Chrome' http://127.0.0.1:8765/
  exit
fi
exec .venv/bin/python desktop/server.py
