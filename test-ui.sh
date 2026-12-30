#!/bin/sh
# Run the tests that use the app in the emulator, and fetch their pictures.   ./test-ui.sh [NAME_OF_A_TEST ...]
cd "$(dirname "$0")"; E="adb -s ${EMULATOR:-emulator-5554}"; mkdir -p build; what=app.palmwright.MathsTest,app.palmwright.UseTest
[ $# -gt 0 ] && what=$(for t in "$@"; do printf 'app.palmwright.UseTest#%s,' "$t"; done | sed 's/,$//')
$E install -r -g app/build/outputs/apk/x64/debug/app-x64-debug.apk | tail -1; $E install -r -g app/build/outputs/apk/androidTest/x64/debug/app-x64-debug-androidTest.apk | tail -1
$E shell am instrument -w -e class "$what" app.palmwright.test/androidx.test.runner.AndroidJUnitRunner | grep -vE '^$|INSTRUMENTATION_STATUS' | tee build/ui.log
rm -rf build/shots; $E pull /sdcard/Android/data/app.palmwright/files/shots build/shots 2>&1 | tail -1
grep -q "^OK (" build/ui.log # The answer is that of the tests, not of the last command.
