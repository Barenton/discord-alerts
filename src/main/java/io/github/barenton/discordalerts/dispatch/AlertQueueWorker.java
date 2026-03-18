package io.github.barenton.discordalerts.dispatch;

final class AlertQueueWorker implements Runnable {
    private final AlertDispatcher dispatcher;

    AlertQueueWorker(AlertDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @Override
    public void run() {
        dispatcher.runLoop();
    }
}
