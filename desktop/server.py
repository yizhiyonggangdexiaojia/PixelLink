import asyncio
import contextlib
import os
import re
import secrets
import signal
import socket
import ssl
import struct
import subprocess
import sys
from pathlib import Path
from aiohttp import web, WSMsgType

ROOT = Path(__file__).resolve().parents[1]
URL = 'http://127.0.0.1:8765'
PHONE_PORT = int(os.environ.get('PIXELLINK_PORT', '8766'))
if not 1 <= PHONE_PORT <= 65535 or PHONE_PORT == 8765:
    raise ValueError('PIXELLINK_PORT 必须是 1–65535 中除 8765 以外的端口')


def local_ip():
    if sys.platform == 'darwin':
        for interface in ('en0', 'en1', 'en2'):
            addr = subprocess.run(['/usr/sbin/ipconfig', 'getifaddr', interface],
                                  capture_output=True, text=True).stdout.strip()
            if addr and not addr.startswith('169.254.'):
                return addr
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        try:
            s.connect(('192.0.2.1', 80))
            return s.getsockname()[0]
        except OSError:
            return '请检查网络'


def new_code():
    return f'{secrets.randbelow(100000000):08d}'


class Link:
    def __init__(self, grace=3):
        self.phone = self.viewer = None
        self.code = new_code()
        self.status = '等待手机连接'
        self.failures = 0
        self.grace = grace
        self.expiry = None
        self.exit = asyncio.Event()
        self.address = local_ip()
        self.connected = None

    async def update(self, status):
        self.status = status
        viewer = self.viewer
        if viewer and not viewer.closed:
            elapsed = int(asyncio.get_running_loop().time()-self.connected) if self.connected else 0
            with contextlib.suppress(ConnectionError):
                await viewer.send_json(dict(ip=self.address, port=PHONE_PORT, code='' if self.phone else self.code,
                                            status=status, elapsed=elapsed))

    def disconnect(self):
        phone, self.phone = self.phone, None
        if phone:
            self.connected = None
            self.failures = 0
            self.code = new_code()
            self.status = '已断开，可重新配对'
            phone.close()
            # A lost Wi-Fi link must not hold an SSL shutdown open indefinitely.
            asyncio.get_running_loop().call_later(1, phone.transport.abort)

    def expire(self):
        if not self.viewer:
            self.disconnect()
            self.exit.set()

    def cancel_touch(self):
        if self.phone and not self.phone.is_closing():
            self.phone.write(b'c\n')

    async def accept(self, reader, writer):
        try:
            hello = await asyncio.wait_for(reader.readexactly(12), 5)
            if self.phone or not self.viewer or self.exit.is_set():
                return
            if self.failures >= 8 or not secrets.compare_digest(hello, b'PL01'+self.code.encode()):
                self.failures += 1
                await self.update('尝试次数过多，请重启接收端' if self.failures >= 8
                                  else '配对码不匹配，请使用此窗口的 8 位数字')
                return
            self.phone = writer
            self.connected = asyncio.get_running_loop().time()
            writer.write(b'OK')
            await self.update('正在接收画面')
            while self.phone is writer:
                header = await asyncio.wait_for(reader.readexactly(5), 16)
                kind, length = struct.unpack('>BI', header)
                if kind > 2 or length > 8*1024*1024:
                    break
                data = await asyncio.wait_for(reader.readexactly(length), 8)
                if self.phone is not writer:
                    break
                if kind == 2:
                    writer.write(b'ping\n')
                    await self.update(data.decode()[:160])
                elif self.viewer and not self.viewer.closed:
                    viewer = self.viewer
                    try:
                        await asyncio.wait_for(viewer.send_bytes(header[:1]+data), 2)
                    except (ConnectionError, TimeoutError):
                        if viewer is self.viewer:
                            await viewer.close()
        except (OSError, asyncio.IncompleteReadError, TimeoutError, ValueError):
            pass
        finally:
            if self.phone is writer:
                self.disconnect()
                await self.update(self.status)
            writer.close()

    async def page(self, req):
        if req.host != URL[7:]:
            raise web.HTTPForbidden()
        return web.FileResponse(ROOT/'desktop/index.html', headers={
            'X-Frame-Options':'DENY', 'Cache-Control':'no-store', 'Referrer-Policy':'no-referrer'})

    async def ws(self, req):
        if req.headers.get('Origin') != URL or req.host != URL[7:]:
            raise web.HTTPForbidden()
        ws = web.WebSocketResponse(max_msg_size=128, heartbeat=6)
        await ws.prepare(req)
        if self.expiry:
            self.expiry.cancel()
        old, self.viewer = self.viewer, ws
        try:
            if old:
                self.cancel_touch()
                await old.close(code=4001, message=b'replaced')
            if self.viewer is not ws:
                return ws
            self.address = await asyncio.to_thread(local_ip)
            await self.update(self.status)
            if self.phone:
                self.phone.write(b'sync\n')
            async for msg in ws:
                if self.viewer is not ws or msg.type != WSMsgType.TEXT:
                    continue
                if msg.data in ('stop', 'quit'):
                    self.disconnect()
                    if msg.data == 'quit':
                        self.exit.set()
                        await ws.close(code=4002, message=b'exit')
                        break
                    await self.update(self.status)
                elif self.phone and re.fullmatch(r'[dmu] [0-9]{1,5} [0-9]{1,5}|[bhrc]|sync', msg.data):
                    phone = self.phone
                    phone.write((msg.data+'\n').encode())
                    await asyncio.wait_for(phone.drain(), 2)
        except (OSError, TimeoutError):
            pass
        finally:
            if self.viewer is ws:
                self.viewer = None
                self.expiry = asyncio.get_running_loop().call_later(self.grace, self.expire)
                self.cancel_touch()
        return ws


async def main():
    link = Link()
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(ROOT/'private/cert.pem', ROOT/'private/key.pem')
    app = web.Application()
    app.router.add_get('/', link.page)
    app.router.add_get('/ws', link.ws)
    runner = web.AppRunner(app, shutdown_timeout=2)
    await runner.setup()
    loop = asyncio.get_running_loop()
    for sig in (signal.SIGTERM, signal.SIGINT, signal.SIGHUP):
        loop.add_signal_handler(sig, link.exit.set)
    try:
        await web.TCPSite(runner, '127.0.0.1', 8765).start()
        async with await asyncio.start_server(link.accept, '0.0.0.0', PHONE_PORT, ssl=ctx,
                                              ssl_handshake_timeout=5, ssl_shutdown_timeout=1):
            print(URL, link.address, flush=True)
            if '--no-open' not in sys.argv:
                subprocess.run(['open', '-a', 'Google Chrome', URL])
            await link.exit.wait()
    finally:
        link.disconnect()
        if link.viewer:
            await link.viewer.close(code=4002, message=b'exit')
        await runner.cleanup()


if __name__ == '__main__':
    asyncio.run(main())
