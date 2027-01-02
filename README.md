# CarLauncher

หน้าโฮมสำหรับจอ Android ในรถ ออกแบบสำหรับ Honda HR-V e:HEV RS พวงมาลัยขวา และจอ 2000x1200

*An Android home screen for a car head unit, in Thai and English.*

![หน้าหลัก](design/app-1.3.png)

ภาพจากจอจำลอง ความเร็ว ตำแหน่ง และเพลงเป็นข้อมูลทดสอบ

- ความเร็วจาก GPS, แผนที่, เพลงที่เล่นอยู่ (จำเพลงล่าสุดไว้หลังดับเครื่อง), อากาศ และฝุ่น PM2.5
- กดนำทางแล้วแบ่งจอให้เอง Google Maps อยู่ข้างๆ หน้าของเรา
- รถ 3 มิติ เลือกได้ 4 รุ่น (HR-V RS 2025, RS 2022, EL 2022 และ Altis 2014) ใช้นิ้วหมุนดูได้รอบคัน ไฟหน้า ไฟเลี้ยว ประตู และพวงมาลัยขยับตามรถจริง (เฉพาะจอแพลตฟอร์ม SPD)
- ท้องฟ้าหลังรถและสีธีมเปลี่ยนตามเวลาพระอาทิตย์ขึ้นและตกจริง (เปิดได้ในตั้งค่า)
- อัตราสิ้นเปลืองน้ำมันใต้ความเร็ว: เส้นคือตอนนี้ บนสเกล 0 ถึง 50 กม./ล. (ยาวกว่าคือประหยัดกว่า) ตัวเลขข้างรูปหัวจ่ายคือค่าเฉลี่ยจากรถ (เฉพาะจอแพลตฟอร์ม SPD ที่รถส่งค่านี้ ปิดได้ในตั้งค่า)
- ประวัติทริป: เส้นทางและความเร็วทุกวินาที
- เลือกสีรถและสีธีมเอง ตั้งปุ่มลัดเป็นแอปอะไรก็ได้ และเลือกการ์ดที่จะแสดง

ใช้จริงบนจอ Alpha Coustic Q11 (แจ้งว่าเป็น Android 13 แต่ระบบจริงคือ 11) เครื่องเดียว แอปรองรับ Android 9 ขึ้นไป แต่ยังไม่เคยลองบนรุ่นอื่น โปรเจกต์นี้ไม่เกี่ยวข้องกับ Honda หรือเจ้าของแอปที่ปรากฏในภาพ

## วิธีใช้และตั้งค่า

**[อ่านคู่มือพร้อมภาพ](GUIDE.md)** ตั้งแต่[ติดตั้งครั้งแรก](GUIDE.md#1-ติดตั้งครั้งแรก) เปิดสิทธิ์ แบ่งจอ เปลี่ยนสี จนถึง[อัปเดต](GUIDE.md#8-อัปเดต)และ[แก้ปัญหา](GUIDE.md#9-แก้ปัญหา)

โหลดไฟล์ APK ได้ที่ [Releases](https://github.com/kiraro33/CarLauncher/releases/latest) จอดรถก่อนติดตั้ง และ[ลองกล้องถอยในที่โล่ง](GUIDE.md#3-ลองก่อนขับจริง)ก่อนขับจริง

## สร้าง APK

ทำบน Windows ครั้งแรกให้เตรียมเครื่องมือก่อน APK ที่สร้างเองเซ็นด้วยกุญแจคนละดอกกับใน Releases จึงติดตั้งทับกันและอัปเดตจากที่นั่นไม่ได้

1. สร้างโฟลเดอร์ `AndroidDev` ในโฟลเดอร์ผู้ใช้ของคุณ (`$HOME\AndroidDev`) ถ้าอยากใช้ที่อื่น ให้ตั้งตัวแปร `CARLAUNCHER_DEV` เป็นโฟลเดอร์นั้น แล้วเปลี่ยน path ในข้อ 4 ตาม
2. แตก [Temurin JDK 17](https://adoptium.net/temurin/releases/?version=17) แบบ zip ให้ได้ `AndroidDev\jdk\bin\java.exe`
3. แตก [Android command-line tools](https://developer.android.com/studio#command-line-tools-only) ให้ได้ `AndroidDev\sdk\cmdline-tools\latest\bin`
4. ติดตั้งแพ็กเกจ Android (ระบบจะถามให้ยอมรับ license)

   ```powershell
   & "$HOME\AndroidDev\sdk\cmdline-tools\latest\bin\android.exe" --sdk="$HOME\AndroidDev\sdk" sdk install platform-tools emulator "platforms;android-36" "build-tools;36.0.0" "system-images;android-30;google_apis;x86_64"
   ```

จากนั้นโหลดโค้ดและสร้าง ส่วน Gradle จะโหลดเองในครั้งแรก

```powershell
git clone https://github.com/kiraro33/CarLauncher.git
```

```powershell
cd CarLauncher
```

```powershell
powershell -ExecutionPolicy Bypass -File build.ps1
```

ได้ไฟล์ `dist\CarLauncher.apk`

**สำรอง `AndroidDev\home\debug.keystore` ไว้** ไฟล์นี้ถูกสร้างตอน build ครั้งแรก เป็นกุญแจที่ใช้เซ็น APK ของคุณ ถ้าหาย จะอัปเดตทับแอปในรถไม่ได้ ต้องถอนแล้วลงใหม่ และประวัติทริปจะหาย อย่าใส่ไว้ใน repo

## ลองบนคอม

สร้าง APK ก่อน แล้วรัน

```powershell
powershell -ExecutionPolicy Bypass -File simulate.ps1
```

จะเปิดหน้าต่างจอจำลอง Android 11 (แบ่งจอได้เหมือนในรถ) และจำลองการขับรถ ใช้เมาส์แทนนิ้ว ปิดหน้าต่างเพื่อเลิก

## รถขยับตามรถจริง

จอแพลตฟอร์ม SPD มีบริการข้อมูลรถ (`com.spd.carinfo`) แอปอ่านไฟหน้า ไฟเลี้ยว ประตู ฝากระโปรง ฝาท้าย พวงมาลัย เกียร์ถอย และอัตราสิ้นเปลืองน้ำมันจากตรงนี้ อ่านอย่างเดียว ไม่สั่งงานรถ จออื่นจะเห็นรถนิ่งๆ ล้อหมุนตามความเร็ว GPS

ไฟสูง ไฟตัดหมอก และไฟเบรกไม่แสดง เพราะกล่อง CAN ของรถคันที่ทดสอบไม่ส่งข้อมูลนี้ โหมดขับขี่ (Eco, Normal, Sport) ก็ไม่มี เพราะบริการข้อมูลรถของจอไม่แปลค่านี้สำหรับ Honda

## สิ่งที่แอปส่งออกจากเครื่อง

- ตำแหน่งปัดเศษราว 11 กม. ไปที่ Open-Meteo เพื่อดูอากาศ
- พื้นที่แผนที่ที่กำลังแสดง ไปที่ OpenFreeMap เพื่อโหลดแผนที่
- โหลดค่าฝุ่นของทุกสถานีจาก Air4Thai (กรมควบคุมมลพิษ) แล้วเลือกสถานีใกล้สุดในเครื่อง ไม่ส่งตำแหน่ง
- ถาม GitHub ตอนสตาร์ทและวันละครั้งว่ามีรุ่นใหม่ไหม ไม่ส่งข้อมูลรถหรือตำแหน่ง

ประวัติทริปเก็บในจอเท่านั้น ไม่ส่งออก ลบเองเมื่อเกิน 1 ปี ปิดการเก็บเส้นทางได้ในตั้งค่า และลบได้ในหน้าประวัติ คนที่ใช้จอได้จะเห็นประวัตินี้ จึงควรลบก่อนขายรถ ถอนแอปแล้วประวัติหายด้วย

แอปไม่อ่านเนื้อหาการแจ้งเตือน สิทธิ์ Notification access ใช้อ่านชื่อเพลงและสั่งเล่น/หยุดเท่านั้น เพลงล่าสุดและปกเก็บไว้ในจอ

## แก้ไขเอง

- **ส่ง APK รุ่นใหม่ลงรถ:** เพิ่ม `versionCode` และ `versionName` ใน `app/build.gradle.kts` ทุกครั้ง
- **ให้รถอัปเดตเองได้:** สร้าง release ที่ tag เป็น `v` ตามด้วย `versionName` เช่น `v1.1` และแนบไฟล์ `.apk` ไฟล์เดียว อย่าตั้งเป็น pre-release แอปตรวจไฟล์กับค่า SHA-256 ที่ GitHub แจ้ง และ Android รับเฉพาะไฟล์ที่เซ็นด้วยกุญแจเดียวกัน
- **เปิดเองเมื่อสตาร์ท:** หลังสตาร์ท แอปจะเปิดหน้าของเราทับหน้าโฮมเดิมจนกว่าจะอยู่นิ่ง หรือจนแตะจอ และจะรอถ้ารถแจ้งว่าอยู่เกียร์ถอย (ถามได้เฉพาะจอ SPD) ดู `CarStart.kt`
- **ภาพรถ:** เรนเดอร์ด้วย Blender ดู [design/3d](design/3d/README.md) ไฟล์โมเดลไม่อยู่ใน repo นี้
- **สีและตัวหนังสือบนแผนที่:** `app/src/main/assets/map.json`
- **แผนงานและสิ่งที่ยังต้องพิสูจน์:** [PLAN.md](PLAN.md)

## ข้อมูลจาก

แผนที่ © OpenStreetMap contributors, OpenMapTiles, OpenFreeMap · อากาศ Open-Meteo.com · ฝุ่น Air4Thai กรมควบคุมมลพิษ

ภาพรถเรนเดอร์จากโมเดล 3D ["Honda Vezel e:HEV RS (HR-V)"](https://sketchfab.com/3d-models/honda-vezel-ehev-rs-hr-v-bf835b5a5e6f4b79a134db5156992cf0) โดย [Asadawut.Kaewma](https://sketchfab.com/Asadawut.Kaewma) และกระจังหน้า กันชนหน้า ไฟท้ายของรุ่นปี 2022 จาก ["2022 Honda HR-V e:Hev"](https://sketchfab.com/3d-models/2022-honda-hr-v-ehev-e9128a46adc34e5e995ab7e8ad36339c) โดย [tonielpro520](https://sketchfab.com/tonielpro520) และ ["2014 Toyota Corolla E180 EU (with interior)"](https://sketchfab.com/3d-models/2014-toyota-corolla-e180-eu-with-interior-36f95efb0585464cae43a25a3b3392e8) โดย [Armored Wave](https://sketchfab.com/armoredwave) บน Sketchfab ใช้ตามสัญญาอนุญาต [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) มีการดัดแปลง: สี ป้ายทะเบียน ห้องเครื่อง และประตูที่เปิดได้

รหัสอ่านสวิตช์เบรกผ่าน OBD2 และคำตอบตัวอย่างในเทสต์มาจาก [OBDb: Honda HR-V](https://github.com/OBDb/Honda-HR-V) ใช้ตามสัญญาอนุญาต [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/)
