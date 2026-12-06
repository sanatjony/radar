# 📡 Signal Radar (Android)

Uyingizning qaysi qismida va telefonni qaysi tomonga qaratib qo'ysangiz **4G / 5G mobil internet** yoki **Wi-Fi** eng tez ("moshni") ishlashini aniqlovchi Android ilova.

## Imkoniyatlari
- **Jonli Signal Monitori (dBm):** 5G NR, 4G LTE (RSRP, SINR, RSRQ), 3G va Wi-Fi (2.4 / 5 / 6 GHz, RSSI, Link Speed) signal kuchini real vaqtda o'lchaydi.
- **360° Kompas Radari:** Telefonni sekin 360° aylantirganingizda har bir yo'nalishdagi (16 ta sektor) signal kuchini rangli xaritaga chizadi va **eng kuchli yo'nalish burchagini** (`°`) ko'rsatadi.
- **Ovozli Radar (Geiger rejimi):** Kuchli signal tomonga qaratganingizda tezroq va balandroq ovoz chiqaradi.
- **Uy Xonalari Tezkor Skaneri:** Har bir xona/joyda (Deraza oldi, Balkon, Mehmonxona, Yotoqxona va h.k.) 5 soniya ichida **Signal (dBm) + Real Tezlik (Mbps) + Ping (ms)** o'lchab, reyting tuzadi va **🏆 Eng zo'r joy**ni aniq ko'rsatadi.
- **🎯 O'sha joyga qo'yish (Yo'naltirish rejimi):** Eng yaxshi joyni tanlaganingizda jonli kompas orqali telefonni aynan qaysi burchakka burish kerakligini ko'rsatadi va to'g'ri yo'nalishga tushganda vibratsiya beradi.

## Tayyor APK faylni olish (2 xil usul)

### 1-usul (Eng tez — kompyuterga katta dastur yuklamasdan, GitHub orqali)
1. GitHub'da yangi repozitoriy yarating va ushbu `SignalRadar` papkasini yuklang.
2. GitHub'da **Actions** bo'limiga kiring — `Build SignalRadar APK` avtomatik ishga tushadi (~2 daqiqa).
3. Tugagach, pastdagi **Artifacts -> `SignalRadar-debug-apk`** tugmasini bosib tayyor `.apk` faylni telefoningizga yuklab oling va o'rnating.

### 2-usul (Android Studio orqali)
1. **Android Studio** dasturida `SignalRadar` papkasini oching.
2. Menyudan **Build -> Build Bundle(s) / APK(s) -> Build APK(s)** ni bosing.
3. Tayyor APK `app/build/outputs/apk/debug/app-debug.apk` manzilida yaratiladi.
