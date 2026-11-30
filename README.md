# Maktaba (مكتبة)

Offline Android PDF reader. Package `com.temzit.books`, version 5.14 (code 55). No INTERNET permission.

Build: needs JDK 17 and Android SDK build-tools 34 + platform android-34 in `~/sdk/root`.
Signing key is not in this repo. Run:

    VC=55 VN=5.14 KS=/path/to/qari.jks KSPASS=... ./build.sh

Use the same key for every release so updates install in place.
