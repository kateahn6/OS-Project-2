import java.util.*;
import java.util.concurrent.locks.*;
import java.util.concurrent.Semaphore;

public class JobQueue {
    private final int capacity;
    private final ArrayDeque<String> q = new ArrayDeque<>();
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition notEmpty = lock.newCondition();
    private final Condition notFull  = lock.newCondition();
    private final boolean semMode;
    private final Semaphore empty, full;

    final List<String> events = new ArrayList<>();
    private int seq = 0;
    int produced = 0, dequeued = 0, completed = 0, maxOcc = 0;
    long resultSum = 0;

    public JobQueue(int capacity, boolean semMode) {
        this.capacity = capacity;
        this.semMode = semMode;
        this.empty = new Semaphore(capacity);
        this.full  = new Semaphore(0);
    }

    /*
     * Appends one row to the event log with the next sequence number and
     * the current occupancy. Must only be called while holding the lock.
     */
    private void log(String actor, String event, String id, String result) {
        seq++;
        events.add(seq + "," + actor + "," + event + "," + id + "," + q.size() + "," + result);
    }

    /*
     * Adds an id to the tail of the queue, blocking while the queue is full.
     * Logs ENQ for a producer's job or STOP_ENQ for a stop marker from MAIN,
     * then wakes one waiting consumer.
     */
    public void put(String actor, String id) throws InterruptedException {
        if (semMode) {
            empty.acquire();
            lock.lock();
            try {
                q.addLast(id);
                if (q.size() > maxOcc) maxOcc = q.size();
                if (actor.equals("MAIN")) {
                    log(actor, "STOP_ENQ", id, "-");
                } else{
                    produced = produced + 1;
                    log(actor, "ENQ", id, "-");
                }

            } finally {
                lock.unlock();
            }
            full.release();
            return;
        }
        lock.lock();
        try {
            while (q.size() == capacity) {
                notFull.await();
            }
            q.addLast(id);

            if (q.size() > maxOcc) maxOcc = q.size();

            if (actor.equals("MAIN")) {
                log(actor, "STOP_ENQ", id, "-");
            } else{
                produced = produced + 1;
                log(actor, "ENQ", id, "-");
            }
           notEmpty.signal();

        } finally {
            lock.unlock();
        }
    }

    /*
     * Removes and returns the id at the head of the queue, blocking while the
     * queue is empty. Logs DEQ for a job or STOP_GET for a stop marker, then
     * wakes one waiting producer.
     */
    public String get(String actor) throws InterruptedException {
        if (semMode) {
            full.acquire();
            String id;
            lock.lock();
            try {
                id = q.removeFirst();
                if (id.startsWith("STOP")) {
                    log(actor, "STOP_GET", id, "-");
                } else {
                    dequeued = dequeued + 1;
                    log(actor, "DEQ", id, "-");
                }
            } finally {
                lock.unlock();
            }
            empty.release();
            return id;
        }
        lock.lock();
        try {
            while(q.size() == 0){
                notEmpty.await();
            }
            String id = q.removeFirst();

            if (id.startsWith("STOP")) {
                log(actor, "STOP_GET", id, "-");
            } else {
                dequeued = dequeued + 1;
                log(actor, "DEQ", id, "-");
            }

            notFull.signal();

            return id;
        } finally {
            lock.unlock();
        }
    }

    /*
     * Records a finished job: counts it, adds its result to the running sum,
     * and logs a DONE event. Called by a consumer after it has done the work.
     */
    public void recordDone(String actor, String id, long result) {
        lock.lock();
        try {
            completed++;
            resultSum += result;
            log(actor, "DONE", id, String.valueOf(result));
        } finally {
            lock.unlock();
        }
    }
}