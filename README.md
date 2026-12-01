<p align="center">
  <img src="docs/store/icon-512.png" alt="Maktaba app icon" width="128" height="128">
</p>

<h1 align="center">Maktaba (مكتبة)</h1>

<p align="center">An offline PDF reader for Android with shelves, bookmarks, highlights and notes. Arabic first (right to left), also in English.</p>

<table align="center">
  <tr>
    <td><img src="docs/store/screenshots/01-home.jpg" alt="Library" width="220"></td>
    <td><img src="docs/store/screenshots/02-shelves.jpg" alt="Shelves" width="220"></td>
    <td><img src="docs/store/screenshots/03-reader.jpg" alt="Reader" width="220"></td>
  </tr>
</table>

Offline Android PDF reader. Package `com.temzit.books`, version 5.17 (code 58). No INTERNET permission.

Build: needs JDK 17 and Android SDK build-tools 34 + platform android-34 in `~/sdk/root`.
Signing key is not in this repo. Run:

    VC=58 VN=5.17 KS=/path/to/qari.jks KSPASS=... ./build.sh

Use the same key for every release so updates install in place.
