public abstract class SmokeTest {
    public static void main(String[] args) throws InterruptedException {
        // w0 thread
        Thread w0 = new Thread(() -> {
            System.out.println("Worker 0 running");
        });

        // w1 thread here
        Thread w1 = new Thread(() -> {
            System.out.println("Worker 1 running");
        });

        // start both
        w0.start();
        w1.start();

        // join both
        w0.join();
        w1.join();

        // main print
        System.out.println("Main: both workers finished");

    }   // closes main
}       // closes the class
