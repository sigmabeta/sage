#pragma once

#include <algorithm>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstring>

namespace sage::audio {

/**
 * A lock-free single-producer/single-consumer ring of mono float frames.
 *
 * The producer (the render thread, through JNI) only calls write() and queued(); the consumer (the
 * audio callback) only calls read(). Neither side locks or allocates: the storage is a fixed array
 * inside the object, and the two sides coordinate through two monotonic 64-bit counters. The writer
 * owns writeIndex_ and the reader owns readIndex_; each publishes its counter with a release store
 * and reads the other's with an acquire load, so the frames a counter covers are visible before the
 * counter moves.
 *
 * Capacity is a power of two so that a counter maps to a slot with a mask.
 */
template <size_t Capacity>
class SpscFloatRing {
    static_assert(Capacity > 0 && (Capacity & (Capacity - 1)) == 0, "Capacity must be a power of two");

public:
    static constexpr size_t kCapacity = Capacity;

    /**
     * Frames written but not yet read. For the producer it is an upper bound: the reader may advance
     * right after the load, so the true count can only be smaller, and the free space only larger.
     */
    size_t queued() const {
        const uint64_t write = writeIndex_.load(std::memory_order_relaxed);
        const uint64_t read = readIndex_.load(std::memory_order_acquire);
        return static_cast<size_t>(write - read);
    }

    /**
     * Producer side: copies up to `frames` frames in, in at most two contiguous runs, and returns how
     * many fitted. `copy(destination, sourceOffset, count)` fills `count` floats at `destination` from
     * the source starting at `sourceOffset`.
     */
    template <typename Copy>
    size_t write(size_t frames, Copy &&copy) {
        const uint64_t write = writeIndex_.load(std::memory_order_relaxed);
        const uint64_t read = readIndex_.load(std::memory_order_acquire);
        const size_t space = Capacity - static_cast<size_t>(write - read);
        const size_t count = std::min(frames, space);
        if (count == 0) return 0;

        const size_t start = static_cast<size_t>(write & kMask);
        const size_t first = std::min(count, Capacity - start);
        copy(&buffer_[start], size_t{0}, first);
        if (count > first) copy(&buffer_[0], first, count - first);

        writeIndex_.store(write + count, std::memory_order_release);
        return count;
    }

    /**
     * Consumer side: copies up to `frames` frames into `destination` and returns how many were there.
     * Real-time safe: no locks, no allocation, no system calls.
     */
    size_t read(float *destination, size_t frames) {
        const uint64_t read = readIndex_.load(std::memory_order_relaxed);
        const uint64_t write = writeIndex_.load(std::memory_order_acquire);
        const size_t available = static_cast<size_t>(write - read);
        const size_t count = std::min(frames, available);
        if (count == 0) return 0;

        const size_t start = static_cast<size_t>(read & kMask);
        const size_t first = std::min(count, Capacity - start);
        std::memcpy(destination, &buffer_[start], first * sizeof(float));
        if (count > first) std::memcpy(destination + first, &buffer_[0], (count - first) * sizeof(float));

        readIndex_.store(read + count, std::memory_order_release);
        return count;
    }

private:
    static constexpr uint64_t kMask = Capacity - 1;

    // Each counter on its own cache line, so the two threads do not false-share.
    alignas(64) std::atomic<uint64_t> writeIndex_{0};
    alignas(64) std::atomic<uint64_t> readIndex_{0};
    alignas(64) float buffer_[Capacity] = {};
};

}  // namespace sage::audio
