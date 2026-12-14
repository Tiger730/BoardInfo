package com.example.boardinfo;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.util.DisplayMetrics;
import android.util.Size;
import android.view.Display;
import android.view.InputDevice;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Board Info: reads real hardware details from the Android board
 * (CPU, RAM, storage, display, GPU, LAN, Wi-Fi, Bluetooth, USB, camera, touch)
 * and checks them against TOR item 2.1.2.
 *
 * Values that Android does not expose are shown as "ไม่พบ".
 * Values that are inferred (not read directly) are marked "(อนุมาน)".
 */
public class MainActivity extends Activity {

    private TextView tv;
    private String report = "";

    // values used for the TOR check
    private long ramBytes = -1, storageBytes = -1;
    private int physW = -1, physH = -1;
    private boolean hasEthernet = false;
    private Boolean wifiAc = null;
    private String btLevel = null;      // e.g. ">= 5.0"
    private Boolean btAtLeast4 = null;
    private String ramType = null;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = dp(12);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        Button refresh = new Button(this);
        refresh.setText("รีเฟรช");
        refresh.setOnClickListener(v -> collect());
        Button copy = new Button(this);
        copy.setText("คัดลอก");
        copy.setOnClickListener(v -> copyReport());
        Button share = new Button(this);
        share.setText("แชร์");
        share.setOnClickListener(v -> shareReport());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        bar.addView(refresh, lp);
        bar.addView(copy, new LinearLayout.LayoutParams(lp));
        bar.addView(share, new LinearLayout.LayoutParams(lp));
        root.addView(bar);
        Button usbPerm = new Button(this);
        usbPerm.setText("ขอสิทธิ์ USB (เครื่องพิมพ์/เครื่องอ่านบัตร)");
        usbPerm.setOnClickListener(v -> requestUsbPermissions());
        root.addView(usbPerm);

        tv = new TextView(this);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(14);
        tv.setTextIsSelectable(true);
        tv.setText("กำลังอ่านข้อมูล...");
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        root.addView(sv);
        setContentView(root);

        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
        }
        collect();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        collect();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    // ------------------------------------------------------------------ collect

    private void collect() {
        tv.setText("กำลังอ่านข้อมูล...");
        new Thread(() -> {
            final StringBuilder sb = new StringBuilder();
            section(sb, "ระบบ", this::system);
            section(sb, "CPU", this::cpu);
            section(sb, "RAM", this::ram);
            section(sb, "หน่วยเก็บข้อมูล", this::storage);
            section(sb, "หน้าจอ", this::display);
            section(sb, "GPU", this::gpu);
            section(sb, "LAN / เครือข่าย", this::network);
            section(sb, "Wi-Fi", this::wifi);
            section(sb, "Bluetooth", this::bluetooth);
            section(sb, "USB", this::usb);
            section(sb, "กล้อง", this::camera);
            section(sb, "จอสัมผัส / อุปกรณ์ Input", this::input);
            section(sb, "getprop ที่เกี่ยวข้อง", this::props);
            StringBuilder all = new StringBuilder();
            all.append("=== ตรวจตาม TOR ข้อ 2.1.2 ===\n");
            torCheck(all);
            all.append("\n").append(sb);
            report = all.toString();
            runOnUiThread(() -> tv.setText(report));
        }).start();
    }

    private interface Part { void run(StringBuilder sb) throws Throwable; }

    private void section(StringBuilder sb, String title, Part p) {
        sb.append("=== ").append(title).append(" ===\n");
        try { p.run(sb); } catch (Throwable t) { sb.append("อ่านไม่ได้: ").append(t).append('\n'); }
        sb.append('\n');
    }

    private static void kv(StringBuilder sb, String k, Object v) {
        sb.append(k).append(": ").append(v == null || "".equals(v) ? "ไม่พบ" : v).append('\n');
    }

    // ------------------------------------------------------------------ parts

    private void system(StringBuilder sb) {
        kv(sb, "ผู้ผลิต", Build.MANUFACTURER);
        kv(sb, "รุ่น", Build.MODEL);
        kv(sb, "Brand", Build.BRAND);
        kv(sb, "Board", Build.BOARD);
        kv(sb, "Hardware", Build.HARDWARE);
        kv(sb, "Platform", prop("ro.board.platform"));
        if (Build.VERSION.SDK_INT >= 31) {
            kv(sb, "SoC", Build.SOC_MANUFACTURER + " " + Build.SOC_MODEL);
        }
        kv(sb, "Android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        if (Build.VERSION.SDK_INT >= 23) kv(sb, "Security patch", Build.VERSION.SECURITY_PATCH);
        kv(sb, "Build", Build.DISPLAY);
        kv(sb, "Kernel", System.getProperty("os.version"));
        kv(sb, "ABI", join(Build.SUPPORTED_ABIS));
    }

    private void cpu(StringBuilder sb) {
        int n = Runtime.getRuntime().availableProcessors();
        kv(sb, "จำนวนแกน", n);
        // core types from /proc/cpuinfo
        Map<String, Integer> parts = new LinkedHashMap<>();
        String hw = null;
        String cpuinfo = readAll("/proc/cpuinfo");
        if (cpuinfo != null) {
            for (String line : cpuinfo.split("\n")) {
                String l = line.trim();
                if (l.startsWith("CPU part")) {
                    String name = armCore(l.substring(l.indexOf(':') + 1).trim());
                    Integer c = parts.get(name);
                    parts.put(name, c == null ? 1 : c + 1);
                } else if (l.startsWith("Hardware")) {
                    hw = l.substring(l.indexOf(':') + 1).trim();
                }
            }
        }
        if (!parts.isEmpty()) {
            StringBuilder p = new StringBuilder();
            for (Map.Entry<String, Integer> e : parts.entrySet()) {
                if (p.length() > 0) p.append(" + ");
                p.append(e.getValue()).append("x ").append(e.getKey());
            }
            kv(sb, "ชนิดแกน", p);
        }
        if (hw != null) kv(sb, "cpuinfo Hardware", hw);
        // max frequency per core
        Map<String, Integer> freqs = new LinkedHashMap<>();
        long maxAll = 0;
        for (int i = 0; i < n; i++) {
            String f = read("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
            if (f == null) continue;
            try {
                long khz = Long.parseLong(f.trim());
                maxAll = Math.max(maxAll, khz);
                String key = String.format(Locale.US, "%.2f GHz", khz / 1e6);
                Integer c = freqs.get(key);
                freqs.put(key, c == null ? 1 : c + 1);
            } catch (NumberFormatException ignored) { }
        }
        if (!freqs.isEmpty()) {
            StringBuilder p = new StringBuilder();
            for (Map.Entry<String, Integer> e : freqs.entrySet()) {
                if (p.length() > 0) p.append(", ");
                p.append(e.getValue()).append(" แกน @ ").append(e.getKey());
            }
            kv(sb, "ความเร็วสูงสุด", p);
        } else {
            kv(sb, "ความเร็วสูงสุด", null);
        }
        // cache (often not exposed on ARM)
        StringBuilder cache = new StringBuilder();
        for (int j = 0; j < 6; j++) {
            String base = "/sys/devices/system/cpu/cpu0/cache/index" + j + "/";
            String size = read(base + "size");
            if (size == null) continue;
            cache.append("L").append(read(base + "level")).append(" ").append(read(base + "type"))
                    .append(" ").append(size.trim()).append("; ");
        }
        kv(sb, "Cache (cpu0)", cache.length() > 0 ? cache.toString() : null);
    }

    private static String armCore(String part) {
        switch (part.toLowerCase(Locale.US)) {
            case "0xd03": return "Cortex-A53";
            case "0xd04": return "Cortex-A35";
            case "0xd05": return "Cortex-A55";
            case "0xd07": return "Cortex-A57";
            case "0xd08": return "Cortex-A72";
            case "0xd09": return "Cortex-A73";
            case "0xd0a": return "Cortex-A75";
            case "0xd0b": return "Cortex-A76";
            case "0xd0d": return "Cortex-A77";
            case "0xd41": return "Cortex-A78";
            case "0xd46": return "Cortex-A510";
            case "0xd47": return "Cortex-A710";
            case "0xd4d": return "Cortex-A715";
            case "0xd80": return "Cortex-A520";
            case "0xd81": return "Cortex-A720";
            default: return "part " + part;
        }
    }

    private void ram(StringBuilder sb) {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        ramBytes = mi.totalMem;
        kv(sb, "RAM ที่ระบบเห็น", gb(mi.totalMem) + " (ปกติจะน้อยกว่าขนาดชิปเล็กน้อย)");
        kv(sb, "ขนาดชิป RAM (ประมาณ)", roundRam(mi.totalMem) + " GB (อนุมาน)");
        kv(sb, "ว่าง", gb(mi.availMem));

        // RAM type: look in system properties and known files
        List<String> found = new ArrayList<>();
        Map<String, String> all = allProps();
        for (Map.Entry<String, String> e : all.entrySet()) {
            String k = e.getKey().toLowerCase(Locale.US);
            String v = e.getValue().toLowerCase(Locale.US);
            if (k.contains("ddr") || k.contains("dram") || v.contains("lpddr") || v.matches(".*\\bddr[2345]x?\\b.*")) {
                found.add(e.getKey() + " = " + e.getValue());
                String t = ddrToken(v);
                if (t != null && ramType == null) ramType = t;
            }
        }
        for (String f : new String[]{"/proc/ddr_info", "/sys/class/ddr/type", "/sys/kernel/debug/dmc/ddr_type"}) {
            String v = read(f);
            if (v != null) {
                found.add(f + " = " + v.trim());
                String t = ddrToken(v.toLowerCase(Locale.US));
                if (t != null && ramType == null) ramType = t;
            }
        }
        kv(sb, "ชนิด RAM", ramType != null ? ramType : "ระบบไม่เปิดเผย (ดูจากเอกสาร/ชิปบนบอร์ด)");
        for (String s : found) sb.append("  ").append(s).append('\n');

        // memory controller (DMC) frequency
        File devfreq = new File("/sys/class/devfreq");
        String[] names = devfreq.list();
        if (names != null) {
            for (String nm : names) {
                if (!nm.toLowerCase(Locale.US).contains("dmc")) continue;
                String base = "/sys/class/devfreq/" + nm + "/";
                kv(sb, "DMC " + nm + " max", hz(read(base + "max_freq")));
                kv(sb, "DMC " + nm + " freq list", read(base + "available_frequencies"));
            }
        }
    }

    private static String ddrToken(String v) {
        String[] types = {"lpddr5x", "lpddr5", "lpddr4x", "lpddr4", "lpddr3", "ddr5", "ddr4", "ddr3"};
        for (String t : types) if (v.contains(t)) return t.toUpperCase(Locale.US);
        return null;
    }

    private void storage(StringBuilder sb) {
        StatFs st = new StatFs(Environment.getDataDirectory().getPath());
        long dataTotal = st.getBlockCountLong() * st.getBlockSizeLong();
        kv(sb, "พื้นที่ /data", gb(dataTotal) + " (ว่าง " + gb(st.getAvailableBytes()) + ")");
        long biggest = -1;
        for (String dev : new String[]{"mmcblk0", "mmcblk1", "mmcblk2", "sda", "sdb", "sdc", "nvme0n1"}) {
            String size = read("/sys/block/" + dev + "/size");
            if (size == null) continue;
            long bytes;
            try { bytes = Long.parseLong(size.trim()) * 512L; } catch (NumberFormatException e) { continue; }
            if (bytes <= 0) continue;
            String base = "/sys/block/" + dev + "/device/";
            String type = read(base + "type");
            String name = read(base + "name");
            String model = read(base + "model");
            String kind = dev.startsWith("mmc") ? (type != null ? type.trim() : "MMC") : (dev.startsWith("nvme") ? "NVMe" : "UFS/SCSI");
            sb.append(dev).append(": ").append(gb(bytes)).append(" ").append(kind);
            if (name != null) sb.append(" ").append(name.trim());
            if (model != null) sb.append(" ").append(model.trim());
            sb.append('\n');
            biggest = Math.max(biggest, bytes);
        }
        storageBytes = biggest > 0 ? biggest : dataTotal;
        kv(sb, "ความจุชิปเก็บข้อมูล", gb(storageBytes) + (biggest > 0 ? "" : " (อ่านจาก /data)"));
    }

    @SuppressWarnings("deprecation")
    private void display(StringBuilder sb) {
        Display d = getWindowManager().getDefaultDisplay();
        Point real = new Point();
        d.getRealSize(real);
        DisplayMetrics dm = new DisplayMetrics();
        d.getRealMetrics(dm);
        kv(sb, "ความละเอียดที่ใช้งาน (wm size)", real.x + " x " + real.y);
        kv(sb, "Density", dm.densityDpi + " dpi");
        if (Build.VERSION.SDK_INT >= 23) {
            Display.Mode m = d.getMode();
            physW = m.getPhysicalWidth();
            physH = m.getPhysicalHeight();
            kv(sb, "ความละเอียดจริงของแผงจอ", physW + " x " + physH);
            kv(sb, "Refresh rate", String.format(Locale.US, "%.0f Hz", m.getRefreshRate()));
            StringBuilder modes = new StringBuilder();
            for (Display.Mode x : d.getSupportedModes()) {
                modes.append(x.getPhysicalWidth()).append("x").append(x.getPhysicalHeight())
                        .append("@").append(String.format(Locale.US, "%.0f", x.getRefreshRate())).append(" ");
            }
            kv(sb, "โหมดที่รองรับ", modes.toString().trim());
            int a = Math.max(real.x, real.y), c = Math.max(physW, physH);
            int a2 = Math.min(real.x, real.y), c2 = Math.min(physW, physH);
            if (a != c || a2 != c2) {
                sb.append("หมายเหตุ: มีการตั้ง wm size ไม่ตรงกับแผงจอจริง\n");
            }
            if (dm.xdpi > 0 && dm.ydpi > 0) {
                double wIn = physW / dm.xdpi, hIn = physH / dm.ydpi;
                kv(sb, "ขนาดจอ (ประมาณจาก dpi)", String.format(Locale.US, "%.1f นิ้ว (อนุมาน อาจคลาดเคลื่อนถ้าเฟิร์มแวร์ตั้ง dpi ไม่ตรง)", Math.sqrt(wIn * wIn + hIn * hIn)));
            }
        } else {
            physW = real.x;
            physH = real.y;
        }
    }

    private void gpu(StringBuilder sb) {
        EGLDisplay d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] ver = new int[2];
        if (!EGL14.eglInitialize(d, ver, 0, ver, 1)) { kv(sb, "GPU", null); return; }
        int[] attr = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE};
        EGLConfig[] cfg = new EGLConfig[1];
        int[] num = new int[1];
        EGL14.eglChooseConfig(d, attr, 0, cfg, 0, 1, num, 0);
        if (num[0] == 0) { EGL14.eglTerminate(d); kv(sb, "GPU", null); return; }
        EGLContext ctx = EGL14.eglCreateContext(d, cfg[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        EGLSurface surf = EGL14.eglCreatePbufferSurface(d, cfg[0],
                new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
        EGL14.eglMakeCurrent(d, surf, surf, ctx);
        kv(sb, "GPU", GLES20.glGetString(GLES20.GL_RENDERER));
        kv(sb, "Vendor", GLES20.glGetString(GLES20.GL_VENDOR));
        kv(sb, "OpenGL ES", GLES20.glGetString(GLES20.GL_VERSION));
        EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        EGL14.eglDestroySurface(d, surf);
        EGL14.eglDestroyContext(d, ctx);
        EGL14.eglTerminate(d);
    }

    private void network(StringBuilder sb) throws Exception {
        hasEthernet = getPackageManager().hasSystemFeature("android.hardware.ethernet");
        List<NetworkInterface> ifs = Collections.list(NetworkInterface.getNetworkInterfaces());
        for (NetworkInterface ni : ifs) {
            String n = ni.getName();
            if (n.equals("lo") || n.startsWith("dummy") || n.startsWith("ip6") || n.startsWith("sit") || n.startsWith("tun")) continue;
            if (n.startsWith("eth")) hasEthernet = true;
            sb.append(n).append(ni.isUp() ? " [UP]" : " [DOWN]");
            String speed = read("/sys/class/net/" + n + "/speed");
            if (speed != null && !speed.trim().startsWith("-")) sb.append(" ").append(speed.trim()).append(" Mbps");
            for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                if (a.getAddress().length == 4) sb.append(" ").append(a.getHostAddress());
            }
            sb.append('\n');
        }
        kv(sb, "มีพอร์ต LAN (Ethernet)", hasEthernet ? "มี" : "ไม่พบ");
        sb.append("หมายเหตุ: ความเร็ว LAN จะแสดงเมื่อเสียบสายแลนแล้วเท่านั้น\n");
    }

    @SuppressWarnings("deprecation")
    private void wifi(StringBuilder sb) {
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) { kv(sb, "Wi-Fi", "ไม่มี"); wifiAc = false; return; }
        kv(sb, "เปิดอยู่", wm.isWifiEnabled() ? "ใช่" : "ไม่ (เปิด Wi-Fi ก่อนเพื่อให้อ่านค่าครบ)");
        kv(sb, "รองรับ 5 GHz", wm.is5GHzBandSupported() ? "ใช่" : "ไม่");
        if (Build.VERSION.SDK_INT >= 30) {
            kv(sb, "รองรับ 6 GHz", wm.is6GHzBandSupported() ? "ใช่" : "ไม่");
            boolean n = wm.isWifiStandardSupported(4);   // 802.11n
            boolean ac = wm.isWifiStandardSupported(5);  // 802.11ac
            boolean ax = wm.isWifiStandardSupported(6);  // 802.11ax
            boolean be = Build.VERSION.SDK_INT >= 33 && wm.isWifiStandardSupported(8); // 802.11be
            wifiAc = ac || ax || be;
            kv(sb, "802.11n (Wi-Fi 4)", n ? "รองรับ" : "ไม่");
            kv(sb, "802.11ac (Wi-Fi 5)", ac ? "รองรับ" : "ไม่");
            kv(sb, "802.11ax (Wi-Fi 6)", ax ? "รองรับ" : "ไม่");
            if (Build.VERSION.SDK_INT >= 33) kv(sb, "802.11be (Wi-Fi 7)", be ? "รองรับ" : "ไม่");
        } else {
            sb.append("Android ต่ำกว่า 11 อ่านมาตรฐาน Wi-Fi ไม่ได้\n");
        }
        WifiInfo info = wm.getConnectionInfo();
        if (info != null && info.getNetworkId() != -1) {
            String std = "";
            if (Build.VERSION.SDK_INT >= 30) std = " มาตรฐาน " + wifiStd(info.getWifiStandard());
            kv(sb, "เชื่อมต่ออยู่", info.getFrequency() + " MHz, " + info.getLinkSpeed() + " Mbps" + std);
        }
        String chip = read("/sys/class/rkwifi/chip");
        kv(sb, "ชิป Wi-Fi", chip != null ? chip.trim() : prop("wifi.interface.chip"));
        kv(sb, "Interface", prop("wifi.interface"));
    }

    private static String wifiStd(int s) {
        switch (s) {
            case 1: return "Legacy (a/b/g)";
            case 4: return "802.11n";
            case 5: return "802.11ac";
            case 6: return "802.11ax";
            case 7: return "802.11ad";
            case 8: return "802.11be";
            default: return "ไม่ทราบ";
        }
    }

    private void bluetooth(StringBuilder sb) {
        PackageManager pm = getPackageManager();
        boolean hasBt = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH);
        boolean hasLe = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE);
        kv(sb, "Bluetooth", hasBt ? "มี" : "ไม่มี");
        kv(sb, "Bluetooth Low Energy", hasLe ? "มี (แปลว่า >= 4.0)" : "ไม่มี");
        if (!hasBt) { btAtLeast4 = false; btLevel = "ไม่มี"; return; }
        btAtLeast4 = hasLe;
        btLevel = hasLe ? ">= 4.0" : "< 4.0";
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter a = bm != null ? bm.getAdapter() : null;
        if (a == null) return;
        boolean on = a.isEnabled();
        kv(sb, "เปิดอยู่", on ? "ใช่" : "ไม่ (เปิด Bluetooth ก่อนเพื่อให้อ่านค่าครบ)");
        if (Build.VERSION.SDK_INT >= 26) {
            boolean phy2m = safeBool(a::isLe2MPhySupported);
            boolean coded = safeBool(a::isLeCodedPhySupported);
            boolean ext = safeBool(a::isLeExtendedAdvertisingSupported);
            boolean per = safeBool(a::isLePeriodicAdvertisingSupported);
            kv(sb, "LE 2M PHY (BT 5)", phy2m ? "รองรับ" : "ไม่");
            kv(sb, "LE Coded PHY (BT 5)", coded ? "รองรับ" : "ไม่");
            kv(sb, "Extended Advertising (BT 5)", ext ? "รองรับ" : "ไม่");
            kv(sb, "Periodic Advertising (BT 5)", per ? "รองรับ" : "ไม่");
            if (phy2m || coded || ext) btLevel = ">= 5.0";
        }
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                int le = a.isLeAudioSupported();
                boolean leAudio = le == 10; // BluetoothStatusCodes.FEATURE_SUPPORTED
                kv(sb, "LE Audio (BT 5.2)", leAudio ? "รองรับ" : "ไม่");
                if (leAudio) btLevel = ">= 5.2";
            } catch (Throwable ignored) { }
        }
        kv(sb, "เวอร์ชันโดยประมาณ", btLevel + " (อนุมานจากฟีเจอร์ Android ไม่เปิดเผยเลขเวอร์ชันตรงๆ)");
        if (!on) sb.append("หมายเหตุ: ถ้า Bluetooth ปิดอยู่ ฟีเจอร์ BT 5 อาจแสดงว่า \"ไม่\" ให้เปิดแล้วกดรีเฟรช\n");
    }

    private interface BoolCall { boolean call(); }

    private static boolean safeBool(BoolCall c) {
        try { return c.call(); } catch (Throwable t) { return false; }
    }

    private void usb(StringBuilder sb) {
        // root hubs -> USB 2.0 / 3.0 controllers
        int hubs = 0;
        for (int i = 1; i <= 10; i++) {
            String base = "/sys/bus/usb/devices/usb" + i + "/";
            String speed = read(base + "speed");
            if (speed == null) continue;
            hubs++;
            String sp = speed.trim();
            String label = sp.equals("480") ? "USB 2.0" : (sp.equals("5000") ? "USB 3.0" : (sp.equals("10000") ? "USB 3.1" : (sp.equals("12") ? "USB 1.1" : sp + " Mbps")));
            String ports = read(base + "maxchild");
            sb.append("usb").append(i).append(": ").append(label);
            if (ports != null) sb.append(", ").append(ports.trim()).append(" พอร์ตต่อ root hub");
            sb.append('\n');
        }
        if (hubs == 0) sb.append("อ่าน USB controller ไม่ได้ (ระบบไม่อนุญาต)\n");
        sb.append("หมายเหตุ: จำนวนพอร์ตบน root hub ไม่เท่ากับจำนวนช่องจริงบนบอร์ดเสมอไป ให้นับช่องจริงประกอบ\n");

        // USB version / speed per device from sysfs (if readable), keyed by VID:PID
        Map<String, String> sysInfo = new LinkedHashMap<>();
        String[] devDirs = new File("/sys/bus/usb/devices").list();
        if (devDirs != null) {
            for (String dn : devDirs) {
                if (dn.contains(":") || dn.startsWith("usb")) continue;
                String base = "/sys/bus/usb/devices/" + dn + "/";
                String vid = read(base + "idVendor"), pid = read(base + "idProduct");
                if (vid == null || pid == null) continue;
                String ver = read(base + "version"), spd = read(base + "speed");
                String key = (vid.trim() + ":" + pid.trim()).toUpperCase(Locale.US);
                sysInfo.put(key, "พอร์ต " + dn
                        + (ver != null ? ", USB " + ver.trim() : "")
                        + (spd != null ? ", " + spd.trim() + " Mbps" : ""));
            }
        }

        UsbManager um = (UsbManager) getSystemService(Context.USB_SERVICE);
        if (um == null) return;
        Map<String, UsbDevice> list = um.getDeviceList();
        sb.append("\nอุปกรณ์ที่เสียบอยู่: ").append(list.size()).append('\n');
        boolean needPermission = false;
        for (UsbDevice dev : list.values()) {
            String vp = String.format(Locale.US, "%04X:%04X", dev.getVendorId(), dev.getProductId());
            sb.append("\n• ").append(vp).append(" ");
            try {
                if (dev.getManufacturerName() != null) sb.append(dev.getManufacturerName()).append(" ");
                if (dev.getProductName() != null) sb.append(dev.getProductName());
            } catch (Throwable ignored) { }
            sb.append('\n');
            sb.append("  ประเภท: ").append(usbClass(dev)).append('\n');
            String vendor = knownVendor(dev.getVendorId());
            if (vendor != null) sb.append("  ผู้ผลิตชิป (จาก Vendor ID): ").append(vendor).append('\n');
            if (Build.VERSION.SDK_INT >= 23) {
                try { if (dev.getVersion() != null) sb.append("  เวอร์ชันอุปกรณ์: ").append(dev.getVersion()).append('\n'); }
                catch (Throwable ignored) { }
            }
            String si = sysInfo.get(vp);
            if (si != null) sb.append("  ").append(si).append('\n');
            for (int i = 0; i < dev.getInterfaceCount(); i++) {
                sb.append("  interface ").append(i).append(": class ").append(dev.getInterface(i).getInterfaceClass())
                        .append(", endpoints ").append(dev.getInterface(i).getEndpointCount()).append('\n');
            }

            boolean isCcid = hasClass(dev, 11);
            boolean isPrinter = hasClass(dev, 7);
            if (isCcid || isPrinter) {
                if (!um.hasPermission(dev)) {
                    sb.append("  ต้องกดปุ่ม \"ขอสิทธิ์ USB\" แล้วอนุญาต เพื่ออ่านรายละเอียดเพิ่ม\n");
                    needPermission = true;
                } else {
                    android.hardware.usb.UsbDeviceConnection conn = um.openDevice(dev);
                    if (conn != null) {
                        try {
                            if (isCcid) ccidDetails(sb, conn.getRawDescriptors());
                            if (isPrinter) printerDetails(sb, conn, dev);
                        } finally {
                            conn.close();
                        }
                    }
                }
            }
        }
        usbNeedsPermission = needPermission;
    }

    private volatile boolean usbNeedsPermission = false;

    private static boolean hasClass(UsbDevice d, int cls) {
        if (d.getDeviceClass() == cls) return true;
        for (int i = 0; i < d.getInterfaceCount(); i++) if (d.getInterface(i).getInterfaceClass() == cls) return true;
        return false;
    }

    /** Parse the CCID class descriptor (type 0x21) -> voltages, clock, data rate (TOR 2.1.3). */
    private static void ccidDetails(StringBuilder sb, byte[] raw) {
        if (raw == null) { sb.append("  อ่าน descriptor ไม่ได้\n"); return; }
        int i = 0;
        while (i + 1 < raw.length) {
            int len = raw[i] & 0xFF, type = raw[i + 1] & 0xFF;
            if (len == 0) break;
            if (type == 0x21 && len >= 0x36 && i + len <= raw.length) {
                int ver = u16(raw, i + 2);
                int volt = raw[i + 5] & 0xFF;
                long protocols = u32(raw, i + 6);
                long defClk = u32(raw, i + 10), maxClk = u32(raw, i + 14);
                long rate = u32(raw, i + 19), maxRate = u32(raw, i + 23);
                StringBuilder v = new StringBuilder();
                if ((volt & 1) != 0) v.append("5V ");
                if ((volt & 2) != 0) v.append("3V ");
                if ((volt & 4) != 0) v.append("1.8V");
                sb.append("  [CCID Smart Card Reader]\n");
                sb.append(String.format(Locale.US, "  CCID version: %x.%02x%n", ver >> 8, ver & 0xFF));
                sb.append("  แรงดันบัตรที่รองรับ: ").append(v.toString().trim()).append('\n');
                sb.append("  Protocol: ").append((protocols & 1) != 0 ? "T=0 " : "").append((protocols & 2) != 0 ? "T=1" : "").append('\n');
                sb.append(String.format(Locale.US, "  สัญญาณนาฬิกา: ค่าเริ่มต้น %.2f MHz, สูงสุด %.2f MHz%n", defClk / 1000.0, maxClk / 1000.0));
                sb.append(String.format(Locale.US, "  ความเร็วรับส่งกับบัตร: ค่าเริ่มต้น %d bps, สูงสุด %d bps%n", rate, maxRate));
                sb.append("  TOR 2.1.3: นาฬิกา >= 4.8 MHz ").append(maxClk >= 4800 ? "✅" : "❌")
                        .append(" | 5V/3V/1.8V ").append((volt & 7) == 7 ? "✅" : "❌").append('\n');
                return;
            }
            i += len;
        }
        sb.append("  ไม่พบ CCID descriptor\n");
    }

    /** IEEE 1284 Device ID (MFG/MDL/CMD) from USB printers that support it. */
    private static void printerDetails(StringBuilder sb, android.hardware.usb.UsbDeviceConnection conn, UsbDevice dev) {
        for (int i = 0; i < dev.getInterfaceCount(); i++) {
            if (dev.getInterface(i).getInterfaceClass() != 7) continue;
            byte[] buf = new byte[1024];
            int n = conn.controlTransfer(0xA1, 0, 0, (i << 8), buf, buf.length, 1000);
            if (n > 2) {
                int len = Math.min(n, ((buf[0] & 0xFF) << 8) | (buf[1] & 0xFF));
                String id = new String(buf, 2, Math.max(0, len - 2), java.nio.charset.StandardCharsets.US_ASCII);
                sb.append("  [Printer] Device ID: ").append(id.trim()).append('\n');
            } else {
                sb.append("  [Printer] เครื่องไม่ส่ง Device ID (ปกติสำหรับเครื่องพิมพ์ใบเสร็จหลายรุ่น)\n");
            }
            return;
        }
    }

    private static int u16(byte[] b, int o) { return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8); }

    private static long u32(byte[] b, int o) {
        return (b[o] & 0xFFL) | ((b[o + 1] & 0xFFL) << 8) | ((b[o + 2] & 0xFFL) << 16) | ((b[o + 3] & 0xFFL) << 24);
    }

    private static String knownVendor(int vid) {
        switch (vid) {
            case 0x04E6: return "Identiv / SCM Microsystems";
            case 0x072F: return "ACS (Advanced Card Systems)";
            case 0x076B: return "HID Omnikey";
            case 0x096E: return "Feitian";
            case 0x058F: return "Alcor Micro";
            case 0x0BDA: return "Realtek";
            case 0x0483: return "STMicroelectronics (ชิปที่เครื่องพิมพ์ใบเสร็จหลายยี่ห้อใช้)";
            case 0x0416: return "Winbond/Nuvoton";
            case 0x1FC9: return "NXP";
            case 0x28E9: return "GigaDevice";
            case 0x0FE6: return "ICS Advent (พบในเครื่องพิมพ์ thermal)";
            case 0x04B8: return "Epson";
            case 0x0519: return "Star Micronics";
            case 0x1504: return "Bixolon";
            case 0x1A86: return "WCH (QinHeng)";
            case 0x10C4: return "Silicon Labs";
            case 0x0403: return "FTDI";
            case 0x0C2E: return "Honeywell (Metrologic)";
            case 0x05E0: return "Zebra (Symbol)";
            case 0x1EAB: return "Newland";
            case 0x0C45: return "Sonix (ชิปกล้อง)";
            case 0x05A3: return "ARC (ชิปกล้อง)";
            case 0x1BCF: return "Sunplus (ชิปกล้อง)";
            case 0x046D: return "Logitech";
            case 0x05E3: return "Genesys Logic (USB Hub)";
            case 0x1A40: return "Terminus (USB Hub)";
            case 0x222A: return "ILITEK (Touch)";
            case 0x0EEF: return "eGalax (Touch)";
            default: return null;
        }
    }

    private void requestUsbPermissions() {
        UsbManager um = (UsbManager) getSystemService(Context.USB_SERVICE);
        if (um == null) return;
        Intent intent = new Intent("com.example.boardinfo.USB_PERMISSION");
        intent.setPackage(getPackageName());
        int flags = Build.VERSION.SDK_INT >= 23 ? android.app.PendingIntent.FLAG_IMMUTABLE : 0;
        android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(this, 0, intent, flags);
        int asked = 0;
        for (UsbDevice dev : um.getDeviceList().values()) {
            if ((hasClass(dev, 11) || hasClass(dev, 7)) && !um.hasPermission(dev)) {
                um.requestPermission(dev, pi);
                asked++;
            }
        }
        Toast.makeText(this, asked == 0 ? "ได้สิทธิ์ครบแล้ว กดรีเฟรช" : "กดอนุญาต แล้วกดรีเฟรช (ถ้ามีหลายเครื่อง กดปุ่มนี้ซ้ำ)", Toast.LENGTH_LONG).show();
    }

    private static String usbClass(UsbDevice d) {
        int c = d.getDeviceClass();
        if (c == 0 && d.getInterfaceCount() > 0) c = d.getInterface(0).getInterfaceClass();
        switch (c) {
            case 3: return "HID เช่น สแกนเนอร์/ทัช/คีย์บอร์ด";
            case 7: return "Printer";
            case 8: return "Storage";
            case 9: return "Hub";
            case 11: return "Smart Card Reader";
            case 14: return "Camera (UVC)";
            case 0xE0: return "Wireless";
            case 0xFF: return "Vendor specific";
            default: return "class " + c;
        }
    }

    private void camera(StringBuilder sb) throws Exception {
        CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        String[] ids = cm.getCameraIdList();
        if (ids.length == 0) { sb.append("ไม่พบกล้อง (กล้อง USB บางรุ่นไม่แสดงในระบบกล้องของ Android)\n"); return; }
        for (String id : ids) {
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
            String f = facing == null ? "?" : (facing == CameraCharacteristics.LENS_FACING_FRONT ? "หน้า"
                    : facing == CameraCharacteristics.LENS_FACING_BACK ? "หลัง" : "ภายนอก/USB");
            sb.append("กล้อง ").append(id).append(" (").append(f).append(")\n");
            Rect active = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            if (active != null) {
                long px = (long) active.width() * active.height();
                sb.append(String.format(Locale.US, "  Effective pixels (active array): %d x %d = %.2f MP%n",
                        active.width(), active.height(), px / 1e6));
            }
            Size pa = ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
            if (pa != null) {
                sb.append(String.format(Locale.US, "  Pixel array: %d x %d = %.2f MP%n",
                        pa.getWidth(), pa.getHeight(), (long) pa.getWidth() * pa.getHeight() / 1e6));
            }
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map != null) {
                Size best = null;
                Size[] sizes = map.getOutputSizes(android.graphics.ImageFormat.JPEG);
                if (sizes == null || sizes.length == 0) sizes = map.getOutputSizes(android.graphics.ImageFormat.YUV_420_888);
                if (sizes != null) {
                    for (Size s : sizes) if (best == null || (long) s.getWidth() * s.getHeight() > (long) best.getWidth() * best.getHeight()) best = s;
                }
                if (best != null) {
                    sb.append(String.format(Locale.US, "  ภาพใหญ่สุดที่ส่งออกได้: %d x %d = %.2f MP%n",
                            best.getWidth(), best.getHeight(), (long) best.getWidth() * best.getHeight() / 1e6));
                }
            }
        }
        sb.append("หมายเหตุ: Effective pixels ใช้ค่า active array ของเซนเซอร์\n");
    }

    private void input(StringBuilder sb) {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d == null || d.isVirtual()) continue;
            boolean touch = d.supportsSource(InputDevice.SOURCE_TOUCHSCREEN);
            sb.append(touch ? "[จอสัมผัส] " : "  ").append(d.getName());
            if (Build.VERSION.SDK_INT >= 19) sb.append(String.format(Locale.US, " (%04X:%04X)", d.getVendorId(), d.getProductId()));
            sb.append('\n');
        }
    }

    private void props(StringBuilder sb) {
        Map<String, String> all = allProps();
        String[] keys = {"ddr", "dram", "emmc", "ufs", "wifi", "bluetooth", "bt.", "soc", "chip", "board", "platform", "product.model", "lcd", "panel", "hdmi"};
        int count = 0;
        for (Map.Entry<String, String> e : all.entrySet()) {
            String k = e.getKey().toLowerCase(Locale.US);
            for (String key : keys) {
                if (k.contains(key)) {
                    sb.append(e.getKey()).append(" = ").append(e.getValue()).append('\n');
                    count++;
                    break;
                }
            }
            if (count > 150) { sb.append("...\n"); break; }
        }
        if (count == 0) sb.append("ไม่พบ\n");
    }

    // ------------------------------------------------------------------ TOR check

    private void torCheck(StringBuilder sb) {
        tor(sb, "(1) RAM DDR3 ขึ้นไป >= 4 GB",
                ramBytes > 0 ? (roundRam(ramBytes) >= 4 ? 1 : 0) : -1,
                (ramBytes > 0 ? roundRam(ramBytes) + " GB" : "?") + (ramType != null ? " " + ramType : " (ชนิด RAM ระบบไม่เปิดเผย)"));
        tor(sb, "(2) หน่วยเก็บข้อมูล >= 32 GB",
                storageBytes > 0 ? (storageBytes >= 30L * 1000 * 1000 * 1000 ? 1 : 0) : -1,
                storageBytes > 0 ? gb(storageBytes) : "?");
        int lo = Math.min(physW, physH), hi = Math.max(physW, physH);
        tor(sb, "(3) จอ >= 1920 x 1200 (แผงจอจริง)",
                physW > 0 ? (hi >= 1920 && lo >= 1200 ? 1 : 0) : -1,
                physW > 0 ? physW + " x " + physH : "?");
        tor(sb, "(4) LAN 10/100 ขึ้นไป", hasEthernet ? 1 : 0, hasEthernet ? "มี" : "ไม่พบ");
        tor(sb, "(5a) Wi-Fi 802.11ac", wifiAc == null ? -1 : (wifiAc ? 1 : 0),
                wifiAc == null ? "อ่านไม่ได้ (เปิด Wi-Fi แล้วรีเฟรช)" : (wifiAc ? "รองรับ" : "ไม่รองรับ"));
        tor(sb, "(5b) Bluetooth 4.0", btAtLeast4 == null ? -1 : (btAtLeast4 ? 1 : 0), btLevel);
        tor(sb, "(6) USB 2.0 >= 3 ช่อง", -1, "นับช่องจริงบนบอร์ด (ดูหัวข้อ USB)");
        tor(sb, "(7) Android 11 ขึ้นไป", Build.VERSION.SDK_INT >= 30 ? 1 : 0, "Android " + Build.VERSION.RELEASE);
        sb.append("✅ ผ่าน  ❌ ไม่ผ่าน  ❓ ต้องตรวจเพิ่ม\n");
    }

    private static void tor(StringBuilder sb, String item, int ok, String value) {
        sb.append(ok == 1 ? "✅ " : ok == 0 ? "❌ " : "❓ ").append(item).append(": ").append(value).append('\n');
    }

    // ------------------------------------------------------------------ helpers

    private static String read(String path) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            String line = r.readLine();
            return line;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String readAll(String path) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            return sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private Map<String, String> propCache;

    private synchronized Map<String, String> allProps() {
        if (propCache != null) return propCache;
        Map<String, String> m = new LinkedHashMap<>();
        try {
            Process p = Runtime.getRuntime().exec("getprop");
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) {
                int a = line.indexOf("]: [");
                if (line.startsWith("[") && a > 0 && line.endsWith("]")) {
                    m.put(line.substring(1, a), line.substring(a + 4, line.length() - 1));
                }
            }
            p.waitFor();
        } catch (Throwable ignored) { }
        propCache = m;
        return m;
    }

    private String prop(String key) {
        String v = allProps().get(key);
        return v == null || v.isEmpty() ? null : v;
    }

    private static String gb(long bytes) {
        return String.format(Locale.US, "%.1f GB", bytes / 1e9);
    }

    private static int roundRam(long bytes) {
        double g = bytes / (1024.0 * 1024 * 1024);
        int[] sizes = {1, 2, 3, 4, 6, 8, 12, 16, 24, 32, 64};
        for (int s : sizes) if (g <= s) return s;
        return (int) Math.ceil(g);
    }

    private static String hz(String v) {
        if (v == null) return null;
        try { return String.format(Locale.US, "%.0f MHz", Long.parseLong(v.trim()) / 1e6); }
        catch (NumberFormatException e) { return v; }
    }

    private static String join(String[] a) {
        StringBuilder sb = new StringBuilder();
        for (String s : a) { if (sb.length() > 0) sb.append(", "); sb.append(s); }
        return sb.toString();
    }

    private void copyReport() {
        ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cb.setPrimaryClip(ClipData.newPlainText("Board Info", report));
        Toast.makeText(this, "คัดลอกแล้ว", Toast.LENGTH_SHORT).show();
    }

    private void shareReport() {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, "Board Info " + Build.MODEL);
        i.putExtra(Intent.EXTRA_TEXT, report);
        startActivity(Intent.createChooser(i, "แชร์ข้อมูลบอร์ด"));
    }
}
