import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

public class RaceRepaired {
    static AtomicInteger counter = new AtomicInteger(0);
    static ReentrantLock lock = new ReentrantLock();
    static int step = 0;
    static synchronized void log(String msg) {
        step++;
        System.out.println(step + ". " + msg);
    }

    public static void main(String[] args) throws InterruptedException {
        // w0 thread
        Thread w0 = new Thread(() -> {
            lock.lock();
            try {
                // read counter into a local int called temp, and print it
                int temp = counter.get();
                log("w0 read: " + temp);

                // add 1 to temp, and print it
                temp = temp + 1;
                log("w0 computed: " + temp);
                // write temp back with counter.set(...), and print it
                counter.set(temp);
                log("w0 wrote: " + temp);

            } finally {
                lock.unlock();
            }
        });

        // w1 thread here
        Thread w1 = new Thread(() -> {
            lock.lock();
            try {
                // read counter into a local int called temp
                int temp = counter.get();
                log("w1 read: " + temp);

                // add 1 to temp
                temp = temp + 1;
                log("w1 computed: " + temp);

                // write temp back with counter.set(...)
                counter.set(temp);
                log("w1 wrote: " + temp);
            } finally {
                lock.unlock();
            }
        });

        // start both
        w0.start();
        w1.start();

        // join both
        w0.join();
        w1.join();

        // main print
        System.out.println("Final counter: " + counter.get());
    }   // closes main
}       // closes the class

