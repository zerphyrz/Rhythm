/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

#pragma once

#include "signalsmith-stretch/signalsmith-stretch.h"

#include <cstddef>
#include <cstdint>
#include <deque>
#include <utility>
#include <vector>

namespace zeromix {

/** Piecewise-linear map from an increasing frame index to a source position. */
using PositionMap = std::deque<std::pair<std::int64_t, double>>;
double lookupPosition(const PositionMap& map, double index);
void prunePositions(PositionMap& map, std::int64_t index);

/**
 * Real-time tempo / pitch engine tuned for music.
 *
 *   input -> [time stretch by speed/pitch] -> [band-limited resample by pitch] -> [limiter] -> output
 *
 * Splitting the work this way means "slowed" / "nightcore" playback, where tempo and pitch move
 * together, never touches the phase vocoder: it is a pure sinc resample and stays pristine.
 * At speed 1 / pitch 1 every stage is an identity and 16-bit input comes out bit-exact.
 *
 * Parameters may change between any two calls and nothing is reset when they do: the pitch glides,
 * and entering or leaving the stretcher is crossfaded, so dragging a slider neither clicks nor gaps.
 *
 * Not thread-safe: use from a single (playback) thread.
 */
class TempoPitchEngine {
public:
    TempoPitchEngine(int channels, int sampleRate);

    void setParameters(double speed, double pitch);

    /** Drops all audio and history. The parameters are kept. */
    void reset();

    void writeInt16(const std::int16_t* interleaved, std::size_t frames);
    void writeFloat(const float* interleaved, std::size_t frames);

    /** Signals that no more input follows, so the tail can be rendered. */
    void endInput() { inputEnded_ = true; }

    /** Renders up to maxFrames. Returns fewer (possibly 0) when more input is needed. */
    std::size_t readInt16(std::int16_t* interleaved, std::size_t maxFrames);
    std::size_t readFloat(float* interleaved, std::size_t maxFrames);

    /** Input frame index (since reset) heard at the next frame returned by read*(). */
    double inputPosition() const;

    int channels() const { return static_cast<int>(channels_); }

private:
    using Planar = std::vector<std::vector<float>>;
    /** Growable planar FIFO addressed by absolute frame index; reads outside it are silent. */
    struct Tape {
        Planar data;
        std::int64_t base = 0;

        void clear() {
            for (auto& channel : data) channel.clear();
            base = 0;
        }
        std::int64_t end() const { return base + static_cast<std::int64_t>(data[0].size()); }
        float at(std::size_t channel, std::int64_t index) const {
            const std::int64_t i = index - base;
            const auto& samples = data[channel];
            return i < 0 || i >= static_cast<std::int64_t>(samples.size())
                ? 0.0f
                : samples[static_cast<std::size_t>(i)];
        }
        void discardBefore(std::int64_t index, std::size_t slack);
    };

    enum class Fade { None, ToStretched, ToRaw };

    bool canRead(std::int64_t endExclusive) const {
        return inputEnded_ || endExclusive <= input_.end();
    }

    // Stage A
    bool renderStretchStage();
    bool renderRaw();
    bool engageStretcher(double rate);
    bool runStretcher(double rate);
    void commitBlock(const Planar& block, double startPosition, double endPosition);

    // Stage B
    void resampleFrame(double position, double cutoff, float* frame) const;
    bool renderResampled(std::size_t frames);

    // Stage C
    void limitFrame(const float* frame);

    std::size_t ensureReady(std::size_t frames);
    void consumeReady(std::size_t frames);


    const std::size_t channels_;
    const int sampleRate_;

    double targetSpeed_ = 1.0;
    double targetPitch_ = 1.0;

    // Stage A: time stretch.
    signalsmith::stretch::SignalsmithStretch<float> stretcher_;
    Tape input_;
    bool inputEnded_ = false;
    bool stretching_ = false;
    std::int64_t rawPosition_ = 0;        // next unstretched input frame
    std::int64_t fedInput_ = 0;           // next input frame the stretcher will take
    double feedTarget_ = 0.0;             // exact (fractional) version of fedInput_
    std::int64_t stretcherOutput_ = 0;    // frames the stretcher has produced since engaging
    std::size_t warmupLeft_ = 0;          // stretcher frames still to throw away
    double warmupRate_ = 1.0;
    PositionMap stretcherMap_;
    Fade fade_ = Fade::None;
    std::size_t fadeDone_ = 0;
    std::size_t fadeLength_;
    Planar stretcherIn_;
    Planar stretcherOut_;
    std::vector<float> seekScratch_;
    bool stageAEnded_ = false;

    // Stage B: resampler.
    Tape stretched_;
    PositionMap stretchedMap_;
    double pitch_ = 1.0;
    double resamplePosition_ = 0.0;
    double pitchGlide_;
    std::vector<float> kernel_;
    bool stageBEnded_ = false;

    // Stage C: look-ahead limiter.
    std::size_t lookahead_;
    std::vector<float> delay_;
    std::vector<float> smoothing_;
    std::size_t ringIndex_ = 0;
    double smoothingSum_ = 0.0;
    float releasedGain_ = 1.0f;
    float releaseCoefficient_;
    std::deque<std::pair<std::int64_t, float>> gainMinimum_;
    std::int64_t limiterClock_ = 0;
    std::size_t limiterTailLeft_ = 0;

    std::vector<float> ready_;            // interleaved finished audio
    std::size_t readyOffset_ = 0;         // frames of ready_ already handed out
    std::int64_t resampledFrames_ = 0;
    std::int64_t outputRead_ = 0;
    PositionMap outputMap_;
    std::vector<float> frameScratch_;
};

/**
 * What the app uses. A single vocoder pass has to randomise phases beyond a 2x stretch, which smears
 * tonal music, so tempos below half speed are split across two gentler passes. At every other setting
 * the first pass is an exact pass-through.
 */
class TempoPitchChain {
public:
    TempoPitchChain(int channels, int sampleRate);

    void setParameters(double speed, double pitch);
    void reset();
    void writeInt16(const std::int16_t* interleaved, std::size_t frames);
    void writeFloat(const float* interleaved, std::size_t frames);
    void endInput();
    std::size_t readInt16(std::int16_t* interleaved, std::size_t maxFrames);
    std::size_t readFloat(float* interleaved, std::size_t maxFrames);
    double inputPosition() const;
    int channels() const { return second_.channels(); }

private:
    void pump(bool ended);

    TempoPitchEngine first_;
    TempoPitchEngine second_;
    PositionMap firstMap_;          // first-pass output frame -> input position
    std::int64_t firstOutput_ = 0;
    std::vector<float> scratch_;
};

}  // namespace zeromix
