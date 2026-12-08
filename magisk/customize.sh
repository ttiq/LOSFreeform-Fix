# Executed by Magisk's module installer, not directly.
[ "$BOOTMODE" = true ] || abort "Install using the Magisk app while Android is running."
[ "$API" = 36 ] || abort "Android 16 (API 36) only."
[ "$(getprop sys.boot_completed)" = 1 ] || abort "Android must be fully booted."
[ -f "$MODPATH/LOSFreeform-Fix.apk" ] || abort "APK missing; build the project first."
ui_print "Installing independent LSPosed APK (user 0)..."
size=$(wc -c < "$MODPATH/LOSFreeform-Fix.apk")
result=$(/system/bin/pm install -r --user 0 -S "$size" - < "$MODPATH/LOSFreeform-Fix.apk" 2>&1)
status=$?
ui_print "$result"
[ "$status" = 0 ] || abort "APK install failed. Existing signing key may differ."
# This wrapper has no runtime/root scripts and no system overlay.
touch "$MODPATH/skip_mount"
rm -f "$MODPATH/LOSFreeform-Fix.apk"
ui_print "Enable LOSFreeform Fix in LSPosed; select System Framework (android); reboot."
ui_print "Removing this installer wrapper alone does NOT uninstall the independent APK."
