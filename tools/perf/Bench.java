import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.os.Build;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;

import net.ankio.auto.adapter.ezbookkeeping.BillLinks;
import net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingClient;
import net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingConfig;
import net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingException;
import net.ankio.auto.adapter.ezbookkeeping.EzTransactionCreateRequest;
import net.ankio.auto.adapter.ezbookkeeping.RemoteLink;
import net.ankio.auto.service.ocr.OcrFrame;
import net.ankio.auto.service.ocr.OcrFrameKt;

// Runs as the adb shell user, outside the application. No Android context or permissions.
public final class Bench {
    private static int samples;
    private static String dir;
    private static final String SCOPE = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    interface Task { void run(int i) throws Exception; }

    static void measure(String name, Task task) throws Exception {
        for (int i = -3; i < samples; i++) {
            long start = System.nanoTime();
            task.run(i);
            long ns = System.nanoTime() - start;
            if (i >= 0) System.out.println("sample " + name + " " + ns);
        }
    }

    static void require(boolean condition) {
        if (!condition) throw new AssertionError("benchmark result mismatch");
    }

    static String hash(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    static Bitmap prepare(Bitmap hardware, boolean legacy) {
        Bitmap src = hardware.copy(Bitmap.Config.ARGB_8888, false);
        OcrFrame f = OcrFrameKt.ocrFrame(src.getWidth(), src.getHeight(), 103);
        Bitmap out;
        if (legacy) {
            Bitmap crop = Bitmap.createBitmap(src, 0, f.getTop(), src.getWidth(), f.getSourceHeight());
            out = Bitmap.createScaledBitmap(crop, f.getWidth(), f.getHeight(), true);
            if (crop != out && crop != src) crop.recycle();
        } else {
            Matrix m = new Matrix();
            m.setScale((float) f.getWidth() / src.getWidth(), (float) f.getHeight() / f.getSourceHeight());
            out = Bitmap.createBitmap(src, 0, f.getTop(), src.getWidth(), f.getSourceHeight(), m, true);
        }
        if (src != out) src.recycle();
        return out;
    }

    static byte[] encode(Bitmap image, Bitmap.CompressFormat format) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        require(image.compress(format, 60, bytes));
        return bytes.toByteArray();
    }

    static void image() throws Exception {
        Bitmap source = Bitmap.createBitmap(1440, 3168, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(source);
        canvas.drawColor(0xfffafafa);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(64);
        for (int i = 0; i < 32; i++) {
            paint.setColor(0xff223344 + i * 113);
            int y = 130 + i * 91;
            canvas.drawRect(61, y, 310 + i * 9, y + 34, paint);
            int[] digits = {63, 6, 91, 79, 102, 109, 125, 7, 127, 111};
            int[][] segments = {{0,0,30,5},{25,0,30,28},{25,28,30,56},{0,51,30,56},
                {0,28,5,56},{0,0,5,28},{0,25,30,30}};
            for (int d = 0; d < 10; d++) {
                int x = 790 + d * 53;
                for (int k = 0; k < segments.length; k++) {
                    int[] s = segments[k];
                    if ((digits[(i + d) % 10] & (1 << k)) != 0)
                        canvas.drawRect(x+s[0], y+s[1], x+s[2], y+s[3], paint);
                }
            }
        }
        System.out.println("input_png " + hash(encode(source, Bitmap.CompressFormat.PNG)));
        Bitmap hardware = source.copy(Bitmap.Config.HARDWARE, false);
        source.recycle();
        Bitmap a = prepare(hardware, true);
        Bitmap b = prepare(hardware, false);
        require(a.sameAs(b) && Arrays.equals(encode(a, Bitmap.CompressFormat.JPEG), encode(b, Bitmap.CompressFormat.JPEG)));
        System.out.println("output " + b.getWidth() + "x" + b.getHeight());
        a.recycle();
        b.recycle();
        measure("local_prepare", i -> prepare(hardware, false).recycle());
        measure("vision_prepare", i -> {
            Bitmap out = prepare(hardware, false);
            require(!Base64.encodeToString(encode(out, Bitmap.CompressFormat.JPEG), Base64.NO_WRAP).isEmpty());
            out.recycle();
        });
        hardware.recycle();
    }

    static void links(int count) throws Exception {
        BillLinks history = new BillLinks("");
        for (int id = 1; id <= count; id++) {
            history.put(new RemoteLink(SCOPE, id, "1000000000000" + id, null, "single:3:1700000000:1:null:1000:null:2"));
        }
        String json = history.toJson();
        System.out.println("links_bytes_" + count + " " + json.length());
        measure("restore_" + count, i -> require(new BillLinks(json).find(SCOPE, count) != null));
        if (count == 2000) {
            history.put(SCOPE, 2001, "new");
            BillLinks restored = new BillLinks(history.toJson());
            require(restored.find(SCOPE, 1) == null && restored.find(SCOPE, 2) != null &&
                "new".equals(restored.get(SCOPE, 2001)) && restored.find("other", 2001) == null);
        }
        measure("append_" + count, i -> {
            int id = 5000 + i;
            history.put(new RemoteLink(SCOPE, id, "1000000000000" + id, null, "single:3:1700000000:1:null:1000:null:2"));
            require(history.toJson().length() > 0);
        });
        require(new BillLinks(history.toJson()).find(SCOPE, 4999 + samples) != null);
        measure("restore_append_" + count, i -> {
            BillLinks restored = new BillLinks(json);
            restored.put(SCOPE, 5000 + i, "new");
            require(restored.toJson().length() > 0);
        });
    }

    static void insert(SQLiteDatabase db, int start, int rows) {
        db.beginTransaction();
        try {
            for (int id = start; id < start + rows; id++) {
                db.execSQL("INSERT INTO BillInfoModel VALUES (?,'Expend','CNY',?,0,?,'Store','Item','Food','','Book','A','','demo',?,'test',?,'',0,'','',0,'','')",
                    new Object[]{id, id % 100, 1700000000000L + (id * 97 % 2500) * 1000L,
                        id % 7 == 0 ? 1 : -1, id % 11 == 0 ? "Edited" : "Synced"});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    static String read(SQLiteDatabase db, String sql) {
        StringBuilder values = new StringBuilder();
        try (Cursor cursor = db.rawQuery(sql, null)) {
            while (cursor.moveToNext()) values.append(cursor.getLong(0)).append(',');
        }
        return values.toString();
    }

    static void database() throws Exception {
        List<String> ddl = Files.readAllLines(Paths.get(dir, "schema.sql"));
        File path = new File(dir, "synthetic.db");
        require(!path.exists());
        String[] queries = {
            "SELECT COUNT(*) FROM BillInfoModel WHERE state='Edited' AND groupId=-1",
            "SELECT * FROM BillInfoModel WHERE money=12 AND time BETWEEN 1700000000000 AND 1700000200000 AND groupId=-1 ORDER BY time ASC",
            "SELECT * FROM BillInfoModel WHERE groupId=-1 AND state IN ('Edited','Synced') ORDER BY time DESC,id ASC LIMIT 30 OFFSET 60"
        };
        String[] labels = {"count", "duplicate", "page"};
        String[] reference = new String[queries.length];
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(path, null)) {
            db.execSQL(ddl.get(0));
            insert(db, 1, 5000);
            for (String variant : new String[]{"before", "after"}) {
                if (variant.equals("after")) {
                    for (String sql : ddl.subList(1, ddl.size())) db.execSQL(sql);
                }
                System.out.println("db_pages_" + variant + " " + read(db, "PRAGMA page_count").replace(",", ""));
                for (int j = 0; j < queries.length; j++) {
                    final String sql = queries[j];
                    if (reference[j] == null) reference[j] = read(db, sql);
                    final String expected = reference[j];
                    require(!expected.isEmpty());
                    measure(labels[j] + "_" + variant, i -> require(expected.equals(read(db, sql))));
                }
            }
        }
        for (String variant : new String[]{"before", "after"}) {
            try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(new File(dir, variant + ".db"), null)) {
                db.execSQL(ddl.get(0));
                if (variant.equals("after")) for (String sql : ddl.subList(1, ddl.size())) db.execSQL(sql);
                insert(db, 1, 5000);
                System.out.println("db_bytes_" + variant + " " + new File(db.getPath()).length());
                measure("insert100_" + variant, i -> insert(db, 5001 + (i + 3) * 100, 100));
            }
        }
    }

    // The synthetic server accepts only the expected ASCII request. No real credentials or routes.
    static void respond(Socket socket, int id, boolean reject) throws Exception {
        try (Socket peer = socket) {
            peer.setSoTimeout(5000);
            BufferedReader in = new BufferedReader(new InputStreamReader(peer.getInputStream(), StandardCharsets.US_ASCII));
            require("POST /api/v1/transactions/add.json HTTP/1.1".equals(in.readLine()));
            int length = -1;
            String line;
            while (!(line = in.readLine()).isEmpty()) {
                if (line.startsWith("Content-Length: ")) length = Integer.parseInt(line.substring(16));
            }
            require(length > 0 && length < 2048);
            char[] body = new char[length];
            for (int offset = 0; offset < length;) {
                int n = in.read(body, offset, length - offset);
                require(n > 0);
                offset += n;
            }
            require(new String(body).contains("\"clientSessionId\":\"bench-" + id + "\""));
            String result = reject ? "{\"success\":false}" : "{\"success\":true,\"result\":{\"id\":\"" + id + "\"}}";
            String response = "HTTP/1.1 " + (reject ? "503 Unavailable" : "200 OK")
                + "\r\nContent-Length: " + result.length() + "\r\nConnection: close\r\n\r\n" + result;
            peer.getOutputStream().write(response.getBytes(StandardCharsets.US_ASCII));
        }
    }

    static void upload() throws Exception {
        EzBookkeepingClient client = new EzBookkeepingClient();
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(new File(dir, "ledger.db"), null)) {
            server.setSoTimeout(10000);
            for (String sql : Files.readAllLines(Paths.get(dir, "schema.sql"))) db.execSQL(sql);
            EzBookkeepingConfig config = new EzBookkeepingConfig("http://127.0.0.1:" + server.getLocalPort(), "test", "", "");
            for (boolean outage : new boolean[]{false, true}) {
                int first = outage ? 10000 : 5000;
                BillLinks history = new BillLinks("");
                for (int i = 1; i <= 2000; i++) history.put(new RemoteLink(SCOPE, i, "synthetic-" + i,
                    null, "single:3:1700000000:1:null:1000:null:2"));
                java.util.concurrent.FutureTask<Integer> stub = new java.util.concurrent.FutureTask<>(() -> {
                    int writes = 0;
                    for (int i = -3; i < samples; i++) {
                        if (outage) respond(server.accept(), first + i, true);
                        respond(server.accept(), first + i, false);
                        writes++;
                    }
                    return writes;
                });
                Thread worker = new Thread(stub);
                worker.setDaemon(true);
                worker.start();
                measure(outage ? "save_503_retry" : "save_ok", i -> {
                    int id = first + i;
                    db.execSQL("INSERT INTO BillInfoModel VALUES (?,'Expend','CNY',10,0,1700000000000,'Store','Item','Food','','Book','A','','demo',-1,'test','Edited','',0,'','',0,'','')",
                        new Object[]{id});
                    EzTransactionCreateRequest request = new EzTransactionCreateRequest(3, "2", 1700000000L,
                        0, "1", 1000L, null, null, false, null, "", "bench-" + id);
                    if (outage) {
                        try {
                            client.addTransaction(config, request);
                            throw new AssertionError("expected 503");
                        } catch (Exception error) {
                            if (!(error instanceof EzBookkeepingException.ApiError) ||
                                ((EzBookkeepingException.ApiError) error).getHttpCode() != 503) throw error;
                        }
                    }
                    String remoteId = client.addTransaction(config, request).getId();
                    require(Integer.toString(id).equals(remoteId));
                    history.put(new RemoteLink(SCOPE, id, remoteId, null, "single:3:1700000000:1:null:1000:null:2"));
                    require(history.toJson().length() > 0);
                    db.execSQL("UPDATE BillInfoModel SET state='Synced' WHERE id=?", new Object[]{id});
                });
                require(stub.get() == samples + 3);
                require(read(db, "SELECT COUNT(*) FROM BillInfoModel WHERE state='Edited'").equals("0,"));
            }
        }
    }

    public static void main(String[] args) throws Exception {
        dir = args[0];
        samples = Integer.parseInt(args[1]);
        System.out.println("device " + Build.MODEL + " Android " + Build.VERSION.RELEASE);
        image();
        database();
        links(100);
        links(2000);
        upload();
        for (String line : Files.readAllLines(Paths.get("/proc/self/status"))) {
            if (line.startsWith("VmHWM:")) System.out.println("peak_rss_kb " + line.split("\\s+")[1]);
        }
        System.out.println("verified true");
    }
}
