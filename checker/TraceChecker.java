import java.nio.file.*;
import java.util.*;

public class TraceChecker {

    /*
     * Prints FAIL with where the problem is (an event number or EOF) and the
     * reason, then exits with status 1.
     */
    static void fail(String where, String why) {
        System.out.println("FAIL " + where + " " + why);
        System.exit(1);
    }

    /*
     * Fails if the value stored for `key` is outside lo..hi. The key must
     * already be present in cfg.
     */
    static void checkRange(Map<String, Integer> cfg, String key, int lo, int hi) {
        int v = cfg.get(key);
        if (v < lo || v > hi) fail("config", key + " out of range " + lo + "-" + hi + ": " + v);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: TraceChecker <config> <events.csv>");
            System.exit(2);
        }
        String configPath = args[0];
        String eventsPath = args[1];

        Map<String, Integer> cfg = new HashMap<>();
        List<String> keys = List.of("seed", "jobs", "producers", "consumers", "capacity", "delay_ms");

        for (String raw : Files.readAllLines(Path.of(configPath))) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;

            int eq = line.indexOf('=');
            if (eq == -1) fail("config", "line has no '=': " + line);

            String key = line.substring(0, eq).trim();
            String val = line.substring(eq + 1).trim();

            if (!keys.contains(key)) fail("config", "unknown key: " + key);
            if (cfg.containsKey(key)) fail("config", "duplicate key: " + key);

            int num = 0;
            try {
                num = Integer.parseInt(val);
            } catch (NumberFormatException e) {
                fail("config", "not an integer: " + key + "=" + val);
            }
            cfg.put(key, num);
        }

        for (String k : keys) {
            if (!cfg.containsKey(k)) fail("config", "missing key: " + k);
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

        List<String> lines = new ArrayList<>();
        lines = Files.readAllLines(Path.of(eventsPath));

        if(lines.isEmpty()){
            fail("EOF" , "Empty File");
        }

        if (!lines.get(0).equals("seq,actor,event,job_id,occupancy,result")) {
            fail("header" , "unexpected header: " + lines.get(0));
        }

        // Line 0 is the header, so line i is event number i.
        for (int i = 1; i < lines.size(); i++) {
            String[] f = lines.get(i).split(",", -1);

            if(f.length != 6){
                fail(String.valueOf(i), "expected 6 fields, found " + f.length);
            }

            int seq = 0;
            try{
                seq = Integer.parseInt(f[0]);
            } catch(NumberFormatException e){
                fail(String.valueOf(i), "seq is not an integer: " + f[0]);
            }

            if (seq != i) fail(String.valueOf(i), "expected seq " + i + ", found " + seq);

            int occupancy = 0;
            try{
                occupancy = Integer.parseInt(f[4]);
            } catch(NumberFormatException e){
                fail(String.valueOf(i), "occupancy is not an integer: " + f[4]);
            }

            if (occupancy < 0 || occupancy > cap) {
                fail(String.valueOf(i), "occupancy out of range 0-" + cap + ": " + occupancy);
            }
        }

        System.out.println(lines.size());

        System.out.println("PASS");
    }
}
