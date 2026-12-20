"""Inspect the distributed artifact, including its merged manifest and dex."""
from pathlib import Path
import os, subprocess, zipfile
base=Path(__file__).resolve().parents[1]
sdk=Path(os.environ.get('ANDROID_HOME',Path.home()/'Library/Android/sdk'))
tools=sdk/'build-tools/35.0.0'
apk=base/'PixelLink.apk'
subprocess.run([tools/'apksigner','verify',apk],check=True)
manifest=subprocess.check_output([tools/'aapt','dump','xmltree',apk,'AndroidManifest.xml'])
assert manifest.count(b'E: service ')==1 and b'local.pixellink.Mirror' in manifest
assert b'android:debuggable' not in manifest
with zipfile.ZipFile(apk) as z:
    assert [z.read(n) for n in z.namelist() if n.endswith('.pem')]==[(base/'private/cert.pem').read_bytes()]
    data=manifest+b''.join(z.read(n) for n in z.namelist())
    for forbidden in (b'accessibility',b'mediaprojection',b'media_projection',b'screenrecord',b'myksu',b'/data/local/tmp',b'private key',b'com.android.shell',b'\x03adb\0'):
        assert forbidden not in data.lower(),forbidden
    assert b'\x02su\0' in data
print('PASS APK signature, trust certificate, service list, su and prohibited references')
