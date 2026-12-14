Board Info - ดึงรายละเอียดฮาร์ดแวร์บอร์ด Android และเช็คตาม TOR ข้อ 2.1.2 / 2.1.3

Build บน GitHub (เหมือน ScreenSize):
  1. สร้าง repository ใหม่ชื่อ BoardInfo
  2. อัปโหลดโฟลเดอร์ BoardInfo ทั้งโฟลเดอร์
  3. สร้างไฟล์ .github/workflows/build.yml ที่ root ของ repository
     (คัดลอกจาก BoardInfo/.github/workflows/build.yml)
  4. ดาวน์โหลด BoardInfo-apk จากแท็บ Actions

ใช้งาน:
  - เปิด Wi-Fi และ Bluetooth ก่อน แล้วกดรีเฟรช เพื่อให้อ่านค่าได้ครบ
  - กด "ขอสิทธิ์ USB" แล้วกดอนุญาต เพื่ออ่านรายละเอียดเครื่องอ่านบัตรและเครื่องพิมพ์
  - กด "แชร์" หรือ "คัดลอก" เพื่อส่งรายงานออก
