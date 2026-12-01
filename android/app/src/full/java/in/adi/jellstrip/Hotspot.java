package in.adi.jellstrip;

import android.Manifest;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.ParcelUuid;

import java.io.File;
import java.io.FileOutputStream;
import java.util.UUID;

/** Instant Hotspot: the Mac finds this phone over Bluetooth (even with no Wi-Fi anywhere) and asks it to turn its hotspot on.
 *  The switch itself is done by the small helper the server started on the phone (apps may not switch tethering). */
final class Hotspot {
    static final UUID SVC = UUID.fromString("7d2a1c40-5e3b-4b8e-9a61-4a5354000001"), CHR = UUID.fromString("7d2a1c40-5e3b-4b8e-9a61-4a5354000002");
    static BluetoothGattServer server; static BluetoothLeAdvertiser adv; static volatile byte[] last = "off".getBytes();

    /** the shared secret: the helper reads it from this app's own folder, the Mac gets it through the hub */
    static String key(Context c) {
        String k = Hub.prefs(c).getString("hs_key", "");
        if (k.isEmpty()) { k = UUID.randomUUID().toString().replace("-", "").substring(0, 12); Hub.prefs(c).edit().putString("hs_key", k).apply(); }
        try {
            File d = c.getExternalFilesDir(null); if (d != null) { d.mkdirs(); File f = new File(d, "hs.tok");
                if (!f.exists() || f.length() != k.length()) try (FileOutputStream o = new FileOutputStream(f)) { o.write(k.getBytes()); } }
        } catch (Exception ignored) {}
        return k;
    }
    /** ask the helper: on / off / state -> "on <ssid>" */
    static String ask(Context c, String cmd) {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new java.net.InetSocketAddress("127.0.0.1", 47123), 1500); s.setSoTimeout(9000);
            s.getOutputStream().write((key(c) + " " + cmd + "\n").getBytes()); s.getOutputStream().flush();
            String r = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream())).readLine();
            return r == null ? "error" : r.trim();
        } catch (Exception e) { return "nohelper"; }
    }

    static synchronized void start(Context c) {
        if (server != null) return;
        if (c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
            || c.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED) return;
        try {
            BluetoothManager bm = c.getSystemService(BluetoothManager.class);
            if (bm.getAdapter() == null || !bm.getAdapter().isEnabled()) return;
            key(c);
            server = bm.openGattServer(c, new BluetoothGattServerCallback() {
                @Override public void onCharacteristicWriteRequest(BluetoothDevice d, int req, BluetoothGattCharacteristic ch, boolean prep, boolean needResp, int off, byte[] v) {
                    String[] p = new String(v).trim().split(" ");
                    boolean ok = p.length == 2 && p[0].equals(key(c)) && (p[1].equals("on") || p[1].equals("off") || p[1].equals("state"));
                    if (needResp) server.sendResponse(d, req, ok ? BluetoothGatt.GATT_SUCCESS : BluetoothGatt.GATT_WRITE_NOT_PERMITTED, 0, null);
                    if (ok) new Thread(() -> last = ask(c, p[1]).getBytes()).start();
                }
                @Override public void onCharacteristicReadRequest(BluetoothDevice d, int req, int off, BluetoothGattCharacteristic ch) {
                    byte[] b = last; int n = Math.max(0, b.length - off); byte[] o = new byte[n]; System.arraycopy(b, Math.min(off, b.length), o, 0, n);
                    server.sendResponse(d, req, BluetoothGatt.GATT_SUCCESS, off, o);
                }
            });
            BluetoothGattService s = new BluetoothGattService(SVC, BluetoothGattService.SERVICE_TYPE_PRIMARY);
            s.addCharacteristic(new BluetoothGattCharacteristic(CHR, BluetoothGattCharacteristic.PROPERTY_READ | BluetoothGattCharacteristic.PROPERTY_WRITE,
                BluetoothGattCharacteristic.PERMISSION_READ | BluetoothGattCharacteristic.PERMISSION_WRITE));
            server.addService(s);
            adv = bm.getAdapter().getBluetoothLeAdvertiser();
            adv.startAdvertising(new AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER).setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM).setConnectable(true).build(),
                new AdvertiseData.Builder().addServiceUuid(new ParcelUuid(SVC)).setIncludeDeviceName(false).build(), new AdvertiseCallback() {});
        } catch (Exception e) { server = null; }
    }
}
