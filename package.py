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
name = 'LOSFreeform-Fix-v1.0.0-alpha02'
output_apk = out/(name+'.apk'); shutil.copyfile(apk, output_apk)
(out/'SHA256SUMS.txt').write_text(f'{hashlib.sha256(output_apk.read_bytes()).hexdigest()}  {output_apk.name}\n', encoding='utf-8')
print(output_apk)
