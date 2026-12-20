"""End-to-end local transport, browser decoding and input regression test."""
import asyncio, sys, ssl, struct, subprocess
from pathlib import Path
from aiohttp import web, ClientSession, WSServerHandshakeError
from playwright.async_api import async_playwright
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'desktop'))
import server

async def test():
    link=server.Link(grace=.5)
    app=web.Application()
    app.router.add_get('/',link.page)
    app.router.add_get('/ws',link.ws)
    runner=web.AppRunner(app)
    await runner.setup()
    site=web.TCPSite(runner,'127.0.0.1',0)
    await site.start()
    server.URL='http://127.0.0.1:'+str(runner.addresses[0][1])
    async with ClientSession() as client:
        try:
            await client.ws_connect(server.URL+'/ws',origin='https://unrelated.example')
            raise AssertionError('origin accepted')
        except WSServerHandshakeError as e:
            assert e.status==403
    ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(server.ROOT/'private/cert.pem',server.ROOT/'private/key.pem')
    tls=ssl.create_default_context(cafile=str(server.ROOT/'private/cert.pem'))
    tls.check_hostname=False
    async with await asyncio.start_server(link.accept,'127.0.0.1',0,ssl=ctx) as srv, async_playwright() as pw:
        port=srv.sockets[0].getsockname()[1]
        browser=await pw.chromium.launch(channel='chrome',headless=True)
        page=await browser.new_page()
        page.on('pageerror',lambda e:print('JS error',e))
        await page.goto(server.URL)
        await page.wait_for_function("document.querySelector('#code').textContent.length==8")
        code=await page.locator('#code').text_content()
        for guess in ['xxxxxxxx',code]:
            r,w=await asyncio.open_connection('127.0.0.1',port,ssl=tls)
            w.write(b'PL01'+guess.encode())
            if guess!=code:
                assert await r.read()==b''
                w.close()
                await page.wait_for_function("document.querySelector('#status').textContent.includes('配对码不匹配')",timeout=2000)
        assert await r.readexactly(2)==b'OK'
        for width,height in [(1080,2400),(2400,1080)]:
            frame=subprocess.check_output(['ffmpeg','-loglevel','error','-f','lavfi','-i',f'color=red:size={width}x{height}','-vframes','1','-c:v','libx264','-preset','ultrafast','-f','h264','-'])
            w.write(struct.pack('>BI',1,len(frame))+frame)
            await page.wait_for_function(f'canvas.width=={width}&&canvas.height=={height}&&!canvas.hidden',timeout=4000)
            assert await page.evaluate('ctx.getImageData(1,1,1,1).data[0]>200')
            await page.locator('canvas').click()
            for a in ['d','u']:
                line=(await asyncio.wait_for(r.readline(),2)).decode().split()
                assert line[0]==a and all(abs(int(n)-5000)<30 for n in line[1:]),line
        await page.keyboard.press('Home')
        assert await r.readline()==b'h\n'
        await page.reload()
        await page.wait_for_function("document.body.classList.contains('online')")
        assert await r.readline()==b'c\n'
        assert await r.readline()==b'sync\n'
        await asyncio.sleep(.65)
        assert not link.exit.is_set()
        w.write(struct.pack('>BI',2,len(b'test'))+b'test')
        assert await r.readline()==b'ping\n'
        await page.locator('#stop').click()
        assert await r.read()==b''
        await page.wait_for_function("canvas.hidden&&document.querySelector('#code').textContent.length==8")
        assert link.code!=code
        w.close()
        nextpage=await browser.new_page()
        await nextpage.goto(server.URL)
        await page.wait_for_function("document.body.classList.contains('closed')",timeout=3000)
        assert await page.locator('#code').text_content()==''
        await page.close()
        await asyncio.sleep(.6)
        assert not link.exit.is_set()
        await nextpage.close()
        await asyncio.wait_for(link.exit.wait(),2)
        await browser.close()
    await runner.cleanup()
    print('PASS origin, pairing, TLS, AVC portrait/landscape, pointer mapping, Home, refresh, heartbeat, disconnect, code rotation, tab handoff and exit')
asyncio.run(asyncio.wait_for(test(),25))
