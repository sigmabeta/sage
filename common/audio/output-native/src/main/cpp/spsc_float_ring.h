#pragma once

#include <algorithm>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstring>

namespace sage::audio {

/**
 * A lock-free single-producer/single-consumer ring of float samples.
 *
 * The producer (the render thread, through JNI) only calls write(), queued(), space() and discard();
 * the consumer (the audio callback) only calls read(). Neither side locks or allocates: the storage is
 * a fixed array inside the object, and the two sides coordinate through monotonic 64-bit counters. The
 * writer owns writeIndex_ and discardUntil_, the reader owns readIndex_; each publishes its counter
 * with a release store and reads the other's with an acquire load, so the samples a counter covers
 * are visible before the counter moves.
 *
 * Discarded samples are free again at once, without waiting for the next read(), unless a read() is
 * running: that one may be copying them. The reader says so with reading_, and the writer sets its
 * discard mark before it looks. Both sides use sequentially consistent operations for these two, so
 * when the writer finds no read running, every later read sees the mark and skips what it covers.
 *
 * Interleaved frames stay whole: the producer writes in multiples of a granule (the channel count),
 * and every counter moves in those multiples, so the consumer only ever sees whole frames.
 *
 * Capacity is a power of two so that a counter maps to a slot with a mask.
 */
template <size_t Capacity>
class SpscFloatRing {
    static_assert(Capacity > 0 && (Capacity & (Capacity - 1)) == 0, "Capacity must be a power of two");

public:
    static constexpr size_t kCapacity = Capacity;

    /**
     * Samples written and not yet read or discarded. For the producer it is an upper bound: the
     * reader may advance right after the load, so the true count can only be smaller.
     */
    size_t queued() const {
        const uint64_t write = writeIndex_.load(std::memory_order_relaxed);
        const uint64_t read = readIndex_.load(std::memory_order_acquire);
        const uint64_t discard = discardUntil_.load(std::memory_order_relaxed);
        return static_cast<size_t>(write - std::max(read, discard));
    }

    /**
     * Producer side: how many samples write() can take now. Until the next write() it only grows.
     *
     * That is all but queued(), except while a read() that began before the last discard() is still
     * running: it may be copying what was discarded, so those samples count as used until it is done.
     */
    size_t space() {
        const uint64_t discard = discardUntil_.load(std::memory_order_relaxed);
        if (reclaimedUntil_ != discard && !reading_.load(std::memory_order_seq_cst)) reclaimedUntil_ = discard;
        const uint64_t write = writeIndex_.load(std::memory_order_relaxed);
        const uint64_t read = readIndex_.load(std::memory_order_acquire);
        return Capacity - static_cast<size_t>(write - std::max(read, reclaimedUntil_));
    }

    /**
     * Producer side: copies up to `samples` samples in, rounded down to whole granules, in at most
     * two contiguous runs, and returns how many fitted: all of them when space() is that much.
     * `copy(destination, sourceOffset, count)` fills `count` floats at `destination` from the source
     * starting at `sourceOffset`.
     */
    template <typename Copy>
    size_t write(size_t samples, size_t granule, Copy &&copy) {
        const uint64_t write = writeIndex_.load(std::memory_order_relaxed);
        const size_t step = granule > 0 ? granule : 1;
        const size_t fit = std::min(samples, space());
        const size_t count = fit - fit % step;
        if (count == 0) return 0;

        const size_t start = static_cast<size_t>(write & kMask);
        const size_t first = std::min(count, Capacity - start);
        copy(&buffer_[start], size_t{0}, first);
        if (count > first) copy(&buffer_[0], first, count - first);

        writeIndex_.store(write + count, std::memory_order_release);
        return count;
    }

    /**
     * Producer side: drops everything written so far. The reader skips it on its next read, so the
     * next samples it plays are the ones written after this call.
     */
    void discard() {
        discardUntil_.store(writeIndex_.load(std::memory_order_relaxed), std::memory_order_seq_cst);
    }

    /**
     * Consumer side: copies up to `samples` samples into `destination` and returns how many were
     * there, after skipping anything the producer discarded. Real-time safe: no locks, no allocation,
     * no system calls.
     */
    size_t read(float *destination, size_t samples) {
        // Before the discard mark is loaded: see the class comment.
        reading_.store(true, std::memory_order_seq_cst);
        const size_t count = copyOut(destination, samples);
        reading_.store(false, std::memory_order_release);
        return count;
    }

private:
    /** The body of read(), between the two changes of reading_. */
    size_t copyOut(float *destination, size_t samples) {
        uint64_t read = readIndex_.load(std::memory_order_relaxed);
        // The discard mark is loaded before the write index: the producer published the index first,
        // so this order never sees a mark beyond the index it reads.
        const uint64_t discard = discardUntil_.load(std::memory_order_seq_cst);
        const uint64_t write = writeIndex_.load(std::memory_order_acquire);
        if (discard > read) read = std::min(discard, write);
        const size_t available = static_cast<size_t>(write - read);
        const size_t count = std::min(samples, available);
        if (count == 0) {
            readIndex_.store(read, std::memory_order_release);
            return 0;
        }

        const size_t start = static_cast<size_t>(read & kMask);
        const size_t first = std::min(count, Capacity - start);
        std::memcpy(destination, &buffer_[start], first * sizeof(float));
        if (count > first) std::memcpy(destination + first, &buffer_[0], (count - first) * sizeof(float));

        readIndex_.store(read + count, std::memory_order_release);
        return count;
    }

    static constexpr uint64_t kMask = Capacity - 1;

    // Each counter on its own cache line, so the two threads do not false-share.
    alignas(64) std::atomic<uint64_t> writeIndex_{0};
    // Producer only: the last discard mark whose samples write() may overwrite.
    uint64_t reclaimedUntil_ = 0;
    alignas(64) std::atomic<uint64_t> discardUntil_{0};
    alignas(64) std::atomic<uint64_t> readIndex_{0};
    // Written by the reader only: whether a read() is running.
    std::atomic<bool> reading_{false};
    alignas(64) float buffer_[Capacity] = {};
};

}  // namespace sage::audio
