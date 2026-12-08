#!/usr/bin/env python3
"""Package a genuine built APK, not a placeholder. Run after Gradle assembleDebug."""
import pathlib, shutil, sys, zipfile, hashlib
root = pathlib.Path(__file__).resolve().parent
apk = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else root/'app/build/outputs/apk/debug/app-debug.apk'
if not apk.is_file(): sys.exit('APK not found; run Gradle first.')
with zipfile.ZipFile(apk) as z:
    if not {'AndroidManifest.xml','classes.dex','assets/xposed_init'}.issubset(z.namelist()):
        sys.exit('APK is missing required module entries.')
    if not z.read('classes.dex').startswith(b'dex\n'):
        sys.exit('classes.dex is invalid.')
    if z.read('assets/xposed_init').strip() != b'io.github.losfreeformfix.SystemHook':
        sys.exit('Unexpected Xposed entry point.')
    # compile-only declarations must never be bundled as actual Xposed classes.
    if any(n.startswith('de/robv/android/xposed/') for n in z.namelist()):
        sys.exit('Unexpected packaged Xposed stubs.')
out = root/'dist'; out.mkdir(exist_ok=True)
name = 'LOSFreeform-Fix-v1.0.0-alpha01'
output_apk = out/(name+'.apk'); shutil.copyfile(apk, output_apk)
output_zip = out/(name+'-Magisk.zip')
with zipfile.ZipFile(output_zip, 'w', zipfile.ZIP_DEFLATED) as z:
    for p in sorted((root/'magisk').rglob('*')):
        if p.is_file(): z.write(p, p.relative_to(root/'magisk').as_posix())
    z.write(output_apk, 'LOSFreeform-Fix.apk')
(out/'SHA256SUMS.txt').write_text(''.join(f'{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}\n' for p in [output_apk, output_zip]), encoding='utf-8')
print(output_apk); print(output_zip)
