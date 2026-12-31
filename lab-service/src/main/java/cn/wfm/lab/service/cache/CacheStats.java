package cn.wfm.lab.service.cache;

import java.util.concurrent.atomic.AtomicLong;

import org.springframework.stereotype.Component;

/** 单实例内存计数器，用来直观看到 L1 / L2 / DB 各自命中次数。 */
@Component
public class CacheStats {

    private final AtomicLong l1Hit = new AtomicLong();
    private final AtomicLong l2Hit = new AtomicLong();
    private final AtomicLong dbHit = new AtomicLong();
    private final AtomicLong nullHit = new AtomicLong();
    private final AtomicLong invalidationPublish = new AtomicLong();
    private final AtomicLong invalidationReceived = new AtomicLong();

    public void incL1Hit() {
        l1Hit.incrementAndGet();
    }

    public void incL2Hit() {
        l2Hit.incrementAndGet();
    }

    public void incDbHit() {
        dbHit.incrementAndGet();
    }

    public void incNullHit() {
        nullHit.incrementAndGet();
    }

    public void incInvalidationPublish() {
        invalidationPublish.incrementAndGet();
    }

    public void incInvalidationReceived() {
        invalidationReceived.incrementAndGet();
    }

    public long l1Hit() {
        return l1Hit.get();
    }

    public long l2Hit() {
        return l2Hit.get();
    }

    public long dbHit() {
        return dbHit.get();
    }

    public long nullHit() {
        return nullHit.get();
    }

    public long invalidationPublish() {
        return invalidationPublish.get();
    }

    public long invalidationReceived() {
        return invalidationReceived.get();
    }

    public void reset() {
        l1Hit.set(0);
        l2Hit.set(0);
        dbHit.set(0);
        nullHit.set(0);
        invalidationPublish.set(0);
        invalidationReceived.set(0);
    }
}
