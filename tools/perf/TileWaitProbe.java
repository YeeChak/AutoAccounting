import android.os.Build;
import android.os.SystemClock;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.DelayKt;
import net.ankio.auto.service.ocr.TileCaptureKt;

// Real Android timers, synthetic foreground identities. No screenshot or UI access.
public final class TileWaitProbe {
    public static void main(String[] args) throws Exception {
        int samples = Integer.parseInt(args[1]);
        System.out.println("device " + Build.MODEL + " Android " + Build.VERSION.RELEASE);
        long[] offsets = {0, 150, 350, 850, 350};
        for (int i = -3; i < samples; i++) {
            CountDownLatch done = new CountDownLatch(offsets.length);
            long[] times = new long[offsets.length];
            for (int j = 0; j < offsets.length; j++) {
                final int index = j;
                long start = SystemClock.uptimeMillis();
                int[] probes = {0};
                TileCaptureKt.<String>awaitTileTarget(start - offsets[j], SystemClock::uptimeMillis, DelayKt::delay,
                    () -> index == 4 && ++probes[0] == 2 ? "changed" : "stable",
                    new Continuation<String>() {
                        public CoroutineContext getContext() { return EmptyCoroutineContext.INSTANCE; }

                        public void resumeWith(Object result) {
                            times[index] = SystemClock.uptimeMillis() - start;
                            if (!Objects.equals(result, index == 0 || index == 4 ? null : "stable")) return;
                            done.countDown();
                        }
                    });
            }
            if (!done.await(3, TimeUnit.SECONDS)) throw new AssertionError("Timeout or unexpected window");
            if (i < 0) continue;
            for (int j = 0; j < times.length; j++) {
                String name = j == 4 ? "changed_350" : "stable_" + offsets[j];
                System.out.println("sample " + name + " " + TimeUnit.MILLISECONDS.toNanos(times[j]));
            }
        }
        System.out.println("verified true");
    }
}
