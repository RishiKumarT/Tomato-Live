package com.tomatolive.tracking.service;

import com.tomatolive.tracking.dto.TrackingUpdate;
import java.io.IOException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class TrackingStream {

    private static final int MAX_WAITING_EVENTS = 100;

    private record Event(String name, TrackingUpdate update, boolean last) {
    }

    private final SseEmitter emitter = new SseEmitter(0L);
    private final BlockingQueue<Event> events = new LinkedBlockingQueue<>(MAX_WAITING_EVENTS);
    private final Thread writer = Thread.ofVirtual().name("tracking-stream").unstarted(this::write);

    TrackingStream(Runnable onClose) {
        Runnable close = () -> {
            writer.interrupt();
            onClose.run();
        };
        emitter.onCompletion(close);
        emitter.onError(error -> close.run());
    }

    SseEmitter start() {
        writer.start();
        return emitter;
    }

    void send(String name, TrackingUpdate update, boolean last) {
        if (!events.offer(new Event(name, update, last))) {
            close();
        }
    }

    void close() {
        writer.interrupt();
        emitter.complete();
    }

    private void write() {
        try {
            Event event;
            do {
                event = events.take();
                emitter.send(SseEmitter.event().name(event.name()).data(event.update(), MediaType.APPLICATION_JSON));
            } while (!event.last());
            emitter.complete();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException | IllegalStateException ex) {
            emitter.completeWithError(ex);
        }
    }
}
