import java.nio.file.*;
import java.util.*;

public class QueueMain {

    /*
     * Prints a config error to stderr and exits with status 1.
     */
    static void fail(String msg) {
        System.err.println("Config error: " + msg);
        System.exit(1);
    }

    /*
     * Fails if the value stored for `key` is outside lo..hi. The key must
     * already be present in cfg.
     */
    static void checkRange(Map<String, Integer> cfg, String key, int lo, int hi) {
        int v = cfg.get(key);
        if (v < lo || v > hi) fail(key + " out of range " + lo + "-" + hi + ": " + v);
    }

    /*
     * Returns how many work units job j costs (1 to 5), fixed by j and seed.
     */
    static int units(int j, int seed) {
        return (1 + (j + seed) % 5);
    }

    /*
     * Returns the result value for job j. It depends only on j and seed, so
     * the total is the same no matter which thread runs which job.
     */
    static long result(int j, int seed) {
        int payload = (37*j + 11*seed) % 1000;
        return payload * units(j, seed) + j;
    }

    /*
     * Reads and validates the config file, runs the producer and consumer
     * threads against one shared JobQueue, shuts the consumers down with one
     * STOP marker each, then writes events.csv and prints the summary.
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 3) fail("usage: QueueMain <config> <cv|sem> <outdir>");
        String outDir = args[2];
        String mode = args[1];
        if(!mode.equals("cv") && !mode.equals("sem")) fail("mode must be cv or sem");

        Map<String, Integer> cfg = new HashMap<>();

        List<String> keys = List.of("seed", "jobs", "producers", "consumers", "capacity", "delay_ms");


        for (String raw : Files.readAllLines(Path.of(args[0]))) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;

            int eq = line.indexOf('=');
            if (eq == -1) fail("line has no '=': " + line);

            String key = line.substring(0, eq).trim();
            String val = line.substring(eq + 1).trim();

            if (!keys.contains(key)) fail("unknown key: " + key);
            if (cfg.containsKey(key)) fail("duplicate key: " + key);

            int num = 0;
            try {
                num = Integer.parseInt(val);
            } catch (NumberFormatException e) {
                fail("not an integer: " + key + "=" + val);
            }
            cfg.put(key, num);
        }

        for (String k : keys) {
            if (!cfg.containsKey(k)) fail("missing key: " + k);
        }

        checkRange(cfg, "seed", 0, 9999);
        checkRange(cfg, "jobs", 0, 10000);
        checkRange(cfg, "producers", 1, 8);
        checkRange(cfg, "consumers", 1, 8);
        checkRange(cfg, "capacity", 1, 64);
        checkRange(cfg, "delay_ms", 0, 10);

        int seed = cfg.get("seed");
        int jobs = cfg.get("jobs");
        int P = cfg.get("producers");
        int C = cfg.get("consumers");
        int cap = cfg.get("capacity");
        int delay = cfg.get("delay_ms");
        JobQueue queue = new JobQueue(cap, mode.equals("sem"));

        List<Thread> producers = new ArrayList<>();
        for (int i = 0; i < P; i++) {
            final int p = i;
            producers.add(new Thread(() -> {
                try {
                    for (int j = p + 1; j <= jobs; j += P) {
                        queue.put("P" + p, String.valueOf(j));
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    System.err.println("P" + p + " interrupted");
                }
            }));
        }

        List<Thread> consumers = new ArrayList<>();
        for (int i = 0; i < C; i++) {
            final int c = i;
            consumers.add(new Thread(() -> {
                String me = "C" + c;
                try {
                    while (true) {
                        String id = queue.get(me);
                        if (id.startsWith("STOP")) break;
                        int j = Integer.parseInt(id);
                        if (delay > 0) Thread.sleep((long) units(j, seed) * delay);
                        long r = result(j, seed);
                        queue.recordDone(me, id, r);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    System.err.println(me + " interrupted");
                }
            }));
        }
        long start = System.nanoTime();

        for (Thread t : consumers) t.start();
        for (Thread t : producers) t.start();

        for (Thread t : producers) t.join();

        for (int k = 1; k <= C; k++) {
            queue.put("MAIN", "STOP" + k);
        }

        for (Thread t : consumers) t.join();

        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        List<String> out = new ArrayList<>();
        out.add("seq,actor,event,job_id,occupancy,result");
        out.addAll(queue.events);
        Files.createDirectories(Path.of(outDir));
        Files.write(Path.of(outDir, "events.csv"), out);

        System.out.println("mode=" + mode);
        System.out.println("jobs=" + jobs);
        System.out.println("produced=" + queue.produced);
        System.out.println("dequeued=" + queue.dequeued);
        System.out.println("completed=" + queue.completed);
        System.out.println("result_sum=" + queue.resultSum);
        System.out.println("max_occupancy=" + queue.maxOcc);
        System.out.println("elapsed_ms=" + elapsedMs);
    }
}