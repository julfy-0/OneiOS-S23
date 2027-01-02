import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Отвечает iOS-шиму на STATUS и SCAN, проверяя палец через fingerprint HAL. Только прототип. */
public class TouchServer {
    static final String A = "android.hardware.biometrics.";
    static IBinder hal;

    static class Callback extends Binder {
        final LinkedBlockingQueue<String> results = new LinkedBlockingQueue<>();
        final LinkedBlockingQueue<Integer> count = new LinkedBlockingQueue<>();
        final LinkedBlockingQueue<Boolean> closed = new LinkedBlockingQueue<>();

        Callback() { attachInterface(null, A + "fingerprint.ISessionCallback"); }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == 16777215) { reply.writeNoException(); reply.writeInt(1); return true; }
            if (code < 1 || code > 16) return super.onTransact(code, data, reply, flags);
            data.enforceInterface(A + "fingerprint.ISessionCallback");
            switch (code) {
                case 4: results.add("ERROR hal"); break;
                case 6: results.add("MATCH 1.00"); break;
                case 7: results.add("NOMATCH"); break;
                case 8:
                case 9: results.add("ERROR lockout"); break;
                case 12: { int[] ids = data.createIntArray(); count.add(ids == null ? 0 : ids.length); break; }
                case 16: closed.add(true); break;
            }
            return true;
        }
    }

    interface Args { void write(Parcel p); }

    static Parcel call(IBinder b, String iface, int code, Args args) throws RemoteException {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        data.writeInterfaceToken(A + iface);
        args.write(data);
        if (!b.transact(code, data, reply, 0)) throw new RemoteException("transact " + code);
        reply.readException();
        data.recycle();
        return reply;
    }

    static IBinder service() throws Exception {
        return (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class)
                .invoke(null, A + "fingerprint.IFingerprint/default");
    }

    static IBinder open(Callback cb) throws Exception {
        hal = service();
        if (hal == null) throw new IllegalStateException("HAL не найден");
        Binder.class.getMethod("markVintfStability").invoke(cb);
        return call(hal, "fingerprint.IFingerprint", 2, p -> {
            p.writeInt(0); p.writeInt(0); p.writeStrongBinder(cb);
        }).readStrongBinder();
    }

    static void close(IBinder s, Callback cb) throws Exception {
        call(s, "fingerprint.ISession", 11, p -> {});
        cb.closed.poll(2, TimeUnit.SECONDS);
    }

    static String status() throws Exception {
        Callback cb = new Callback();
        IBinder s = open(cb);
        call(s, "fingerprint.ISession", 6, p -> {});
        Integer n = cb.count.poll(2, TimeUnit.SECONDS);
        close(s, cb);
        return "STATUS " + (n == null ? 0 : n) + " 0.00";
    }

    static String scan(int ms) throws Exception {
        Callback cb = new Callback();
        IBinder s = open(cb);
        IBinder cancel = call(s, "fingerprint.ISession", 4, p -> p.writeLong(0)).readStrongBinder();
        call(s, "fingerprint.ISession", 12, p -> {
            p.writeInt(0); p.writeInt(540); p.writeInt(1745);
            p.writeFloat(100f); p.writeFloat(100f);
        });
        call(s, "fingerprint.ISession", 14, p -> {});
        String result = cb.results.poll(ms, TimeUnit.MILLISECONDS);
        call(s, "fingerprint.ISession", 13, p -> p.writeInt(0));
        call(cancel, "common.ICancellationSignal", 1, p -> {});
        close(s, cb);
        return result == null ? "TIMEOUT" : result;
    }

    public static void main(String[] argv) throws Exception {
        hal = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class)
                .invoke(null, A + "fingerprint.IFingerprint/default");
        if (hal == null) { System.out.println("HAL не найден"); return; }

        ServerSocket server = new ServerSocket(8765, 4, InetAddress.getByName("127.0.0.1"));
        System.out.println("TouchServer слушает 127.0.0.1:8765");
        while (true) {
            try (Socket c = server.accept()) {
                c.setSoTimeout(3000);
                String line = new BufferedReader(new InputStreamReader(c.getInputStream())).readLine();
                if (line == null) continue;
                String answer = "ERROR unknown request";
                if (line.equals("STATUS")) answer = status();
                else if (line.startsWith("SCAN ")) {
                    answer = scan(Math.min(Integer.parseInt(line.substring(5).trim()), 10000));
                }
                System.out.println(line + " -> " + answer);
                c.getOutputStream().write((answer + "\n").getBytes());
            } catch (Exception e) {
                System.out.println("ошибка: " + e);
            }
        }
    }
}
