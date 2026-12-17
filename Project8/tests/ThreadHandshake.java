class ThreadHandshake {
    public static void main(String[] args) {
        Shared state = new Shared();
        Worker child = new Worker();
        BaseWorker worker = child;
        int ignored = worker.init(state);
        Xinu.threadCreate(worker);
        while (state.read() < 1) Xinu.yield();
        ignored = state.write(2);
        while (state.read() < 3) Xinu.yield();
        Xinu.printint(state.read());
    }
}

class Shared {
    int phase;
    public synchronized int read() { return phase; }
    public synchronized int write(int value) {
        phase = value;
        return this.read();
    }
}

class BaseWorker extends Thread {
    Shared state;
    public int init(Shared shared) {
        state = shared;
        return 0;
    }
    public int advance() { return 99; }
    public void run() { int result = this.advance(); }
}

class Worker extends BaseWorker {
    public int advance() {
        int result = state.write(1);
        while (state.read() < 2) Xinu.yield();
        Xinu.sleep(1);
        result = state.write(3);
        return result;
    }
}
