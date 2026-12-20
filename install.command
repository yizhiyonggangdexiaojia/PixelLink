#!/bin/zsh
set -eu
cd "${0:A:h}"
address="$(/usr/sbin/ipconfig getifaddr en0)"
if [[ -z "$address" ]]; then echo '请先连接 Wi-Fi'; exit 1; fi
mkdir -p build/share
cp PixelLink.apk build/share/PixelLink.apk
url="http://$address:8767/PixelLink.apk"
echo "请在手机上打开 $url 并确认安装，完成后使用 Control+C 关闭下载。"
if command -v qrencode >/dev/null; then
  qrencode -s 9 -o build/install.png "$url"
  open build/install.png
fi
if ! curl -fsS --noproxy '*' "$url" 2>/dev/null | cmp -s - PixelLink.apk; then
  exec .venv/bin/python -m http.server 8767 --bind "$address" --directory build/share
fi
