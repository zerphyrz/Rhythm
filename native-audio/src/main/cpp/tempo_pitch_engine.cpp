/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

#include "tempo_pitch_engine.h"

#include <algorithm>
#include <cmath>
#include <limits>

namespace zeromix {
namespace {

constexpr double kPi = 3.14159265358979323846;
constexpr double kMinRate = 0.1;
constexpr double kMaxRate = 8.0;

// Stretch ratios closer to 1 than this are played unstretched (0.05% is far below audibility).
constexpr double kUnityTolerance = 5.0e-4;

constexpr std::size_t kBlock = 256;

// Resampler kernel: Kaiser-windowed sinc, tabulated and linearly interpolated.
constexpr int kZeroCrossings = 24;
constexpr int kKernelOversampling = 512;
constexpr double kKaiserBeta = 9.0;

double besselI0(double x) {
    double sum = 1.0;
    double term = 1.0;
    for (int k = 1; k < 64; ++k) {
        const double half = x / (2.0 * k);
        term *= half * half;
        sum += term;
        if (term < sum * 1e-14) break;
    }
    return sum;
}

std::vector<float> buildKernel() {
    std::vector<float> kernel(static_cast<std::size_t>(kZeroCrossings * kKernelOversampling + 2), 0.0f);
    const double windowScale = 1.0 / besselI0(kKaiserBeta);
    for (int i = 0; i <= kZeroCrossings * kKernelOversampling; ++i) {
        if (i % kKernelOversampling == 0) {
            kernel[static_cast<std::size_t>(i)] = i == 0 ? 1.0f : 0.0f;  // exact zeros keep unity rate exact
            continue;
        }
        const double x = static_cast<double>(i) / kKernelOversampling;
        const double u = x / kZeroCrossings;
        const double window = besselI0(kKaiserBeta * std::sqrt(std::max(0.0, 1.0 - u * u))) * windowScale;
        kernel[static_cast<std::size_t>(i)] = static_cast<float>(std::sin(kPi * x) / (kPi * x) * window);
    }
    return kernel;
}

double sanitiseRate(double rate) {
    return std::isfinite(rate) ? std::clamp(rate, kMinRate, kMaxRate) : 1.0;
}

}  // namespace

void TempoPitchEngine::Tape::discardBefore(std::int64_t index, std::size_t slack) {
    const std::int64_t surplus = std::min(index, end()) - base;
    if (surplus <= static_cast<std::int64_t>(slack)) return;
    for (auto& channel : data) channel.erase(channel.begin(), channel.begin() + surplus);
    base += surplus;
}

TempoPitchEngine::TempoPitchEngine(int channels, int sampleRate)
    : channels_(static_cast<std::size_t>(std::clamp(channels, 1, 8))),
      sampleRate_(std::clamp(sampleRate, 4000, 768000)),
      stretcher_(0x5EED) {
    stretcher_.presetDefault(static_cast<int>(channels_), static_cast<float>(sampleRate_));

    input_.data.resize(channels_);
    stretched_.data.resize(channels_);
    stretcherIn_.resize(channels_);
    stretcherOut_.assign(channels_, std::vector<float>(kBlock));
    frameScratch_.resize(channels_);

    fadeLength_ = std::max<std::size_t>(kBlock, static_cast<std::size_t>(sampleRate_ / 80));
    pitchGlide_ = 1.0 - std::exp(-1.0 / (0.015 * sampleRate_));
    kernel_ = buildKernel();

    lookahead_ = std::max<std::size_t>(16, static_cast<std::size_t>(sampleRate_ / 250));
    releaseCoefficient_ = static_cast<float>(1.0 - std::exp(-1.0 / (0.08 * sampleRate_)));
    reset();
}

void TempoPitchEngine::setParameters(double speed, double pitch) {
    targetSpeed_ = sanitiseRate(speed);
    targetPitch_ = sanitiseRate(pitch);
}

void TempoPitchEngine::reset() {
    stretcher_.reset();
    input_.clear();
    inputEnded_ = false;
    stretching_ = false;
    rawPosition_ = 0;
    fedInput_ = 0;
    feedTarget_ = 0.0;
    stretcherOutput_ = 0;
    warmupLeft_ = 0;
    stretcherMap_.clear();
    fade_ = Fade::None;
    fadeDone_ = 0;
    stageAEnded_ = false;

    stretched_.clear();
    stretchedMap_.clear();
    pitch_ = targetPitch_;
    resamplePosition_ = 0.0;
    stageBEnded_ = false;

    delay_.assign(lookahead_ * channels_, 0.0f);
    smoothing_.assign(lookahead_, 1.0f);
    smoothingSum_ = static_cast<double>(lookahead_);
    ringIndex_ = 0;
    releasedGain_ = 1.0f;
    gainMinimum_.clear();
    limiterClock_ = 0;
    limiterTailLeft_ = lookahead_;

    ready_.clear();
    readyOffset_ = 0;
    resampledFrames_ = 0;
    outputRead_ = 0;
    outputMap_.clear();
}

void TempoPitchEngine::writeInt16(const std::int16_t* interleaved, std::size_t frames) {
    for (std::size_t c = 0; c < channels_; ++c) {
        auto& channel = input_.data[c];
        const std::size_t start = channel.size();
        channel.resize(start + frames);
        for (std::size_t i = 0; i < frames; ++i) {
            channel[start + i] = static_cast<float>(interleaved[i * channels_ + c]) * (1.0f / 32768.0f);
        }
    }
}

void TempoPitchEngine::writeFloat(const float* interleaved, std::size_t frames) {
    for (std::size_t c = 0; c < channels_; ++c) {
        auto& channel = input_.data[c];
        const std::size_t start = channel.size();
        channel.resize(start + frames);
        for (std::size_t i = 0; i < frames; ++i) {
            const float sample = interleaved[i * channels_ + c];
            channel[start + i] = std::isfinite(sample) ? sample : 0.0f;
        }
    }
}

double lookupPosition(const PositionMap& map, double index) {
    if (map.empty()) return 0.0;
    if (map.size() == 1) return map.front().second;
    auto upper = std::upper_bound(
        map.begin(), map.end(), index,
        [](double value, const auto& point) { return value < static_cast<double>(point.first); });
    if (upper == map.begin()) ++upper;
    if (upper == map.end()) --upper;
    const auto& b = *upper;
    const auto& a = *(upper - 1);
    const double span = static_cast<double>(b.first - a.first);
    if (span <= 0.0) return b.second;
    return a.second + (index - static_cast<double>(a.first)) * (b.second - a.second) / span;
}

void prunePositions(PositionMap& map, std::int64_t index) {
    while (map.size() > 2 && map[1].first <= index) map.pop_front();
}

// --- Stage A: time stretch -------------------------------------------------------------------

void TempoPitchEngine::commitBlock(const Planar& block, double startPosition, double endPosition) {
    // Once the source has ended, stop exactly where its last frame is reached.
    std::size_t frames = kBlock;
    if (inputEnded_) {
        const double sourceEnd = static_cast<double>(input_.end());
        if (startPosition >= sourceEnd) {
            stageAEnded_ = true;
            return;
        }
        if (endPosition >= sourceEnd) {
            const double fraction = (sourceEnd - startPosition) / (endPosition - startPosition);
            frames = std::min(kBlock, static_cast<std::size_t>(std::ceil(fraction * kBlock)));
            stageAEnded_ = true;
        }
    }
    const std::int64_t start = stretched_.end();
    if (stretchedMap_.empty() || stretchedMap_.back().first < start) {
        stretchedMap_.emplace_back(start, startPosition);
    }
    stretchedMap_.emplace_back(start + static_cast<std::int64_t>(kBlock), endPosition);
    for (std::size_t c = 0; c < channels_; ++c) {
        stretched_.data[c].insert(stretched_.data[c].end(), block[c].begin(), block[c].begin() + static_cast<std::ptrdiff_t>(frames));
    }
}

bool TempoPitchEngine::renderRaw() {
    // Take a short final block rather than waiting for a full one: at unity this adds no latency.
    if (!canRead(rawPosition_ + static_cast<std::int64_t>(kBlock))) return false;
    for (std::size_t c = 0; c < channels_; ++c) {
        for (std::size_t i = 0; i < kBlock; ++i) {
            stretcherOut_[c][i] = input_.at(c, rawPosition_ + static_cast<std::int64_t>(i));
        }
    }
    const double start = static_cast<double>(rawPosition_);
    rawPosition_ += static_cast<std::int64_t>(kBlock);
    commitBlock(stretcherOut_, start, static_cast<double>(rawPosition_));
    return true;
}

bool TempoPitchEngine::engageStretcher(double rate) {
    // Start early enough that every overlapping window is in place, and discard that lead-in, so the
    // first audible stretched frame lines up in time and phase with the raw signal it takes over from.
    const int outputLatency = stretcher_.outputLatency();
    const double lead = rate * outputLatency;
    const double feedStart = static_cast<double>(rawPosition_) - lead + stretcher_.inputLatency();
    const auto feedFrame = static_cast<std::int64_t>(std::llround(feedStart));
    if (!canRead(feedFrame)) return false;

    const int history = stretcher_.blockSamples() + stretcher_.intervalSamples();
    stretcher_.reset();
    for (auto& channel : stretcherIn_) channel.resize(static_cast<std::size_t>(history));
    for (std::size_t c = 0; c < channels_; ++c) {
        for (int i = 0; i < history; ++i) {
            stretcherIn_[c][static_cast<std::size_t>(i)] = input_.at(c, feedFrame - history + i);
        }
    }
    stretcher_.seek(stretcherIn_, history, rate);

    fedInput_ = feedFrame;
    feedTarget_ = feedStart;
    stretcherOutput_ = 0;
    stretcherMap_.clear();
    warmupLeft_ = static_cast<std::size_t>(2 * outputLatency);
    warmupRate_ = rate;
    stretching_ = true;
    fade_ = Fade::ToStretched;
    fadeDone_ = 0;
    return true;
}

bool TempoPitchEngine::runStretcher(double rate) {
    const std::size_t frames = warmupLeft_ > 0 ? std::min(kBlock, warmupLeft_) : kBlock;
    const double nextTarget = feedTarget_ + rate * static_cast<double>(frames);
    const auto nextFed = static_cast<std::int64_t>(std::llround(nextTarget));
    if (!canRead(nextFed)) return false;

    const auto inputFrames = static_cast<std::size_t>(nextFed - fedInput_);
    for (std::size_t c = 0; c < channels_; ++c) {
        stretcherIn_[c].resize(std::max<std::size_t>(1, inputFrames));
        for (std::size_t i = 0; i < inputFrames; ++i) {
            stretcherIn_[c][i] = input_.at(c, fedInput_ + static_cast<std::int64_t>(i));
        }
    }
    const std::int64_t latency = stretcher_.outputLatency();
    if (stretcherMap_.empty()) {
        stretcherMap_.emplace_back(latency, feedTarget_ - stretcher_.inputLatency());
    }
    stretcher_.process(stretcherIn_, static_cast<int>(inputFrames), stretcherOut_, static_cast<int>(frames));
    stretcherOutput_ += static_cast<std::int64_t>(frames);
    fedInput_ = nextFed;
    feedTarget_ = nextTarget;
    stretcherMap_.emplace_back(stretcherOutput_ + latency, feedTarget_ - stretcher_.inputLatency());
    return true;
}

bool TempoPitchEngine::renderStretchStage() {
    const double rate = targetSpeed_ / targetPitch_;
    const bool wantStretch = std::abs(rate - 1.0) > kUnityTolerance;

    if (!stretching_) {
        if (!wantStretch) return renderRaw();
        if (!engageStretcher(rate)) return false;
    }
    while (warmupLeft_ > 0) {
        const std::size_t frames = std::min(kBlock, warmupLeft_);
        if (!runStretcher(warmupRate_)) return false;
        warmupLeft_ -= frames;
    }
    if (!wantStretch && fade_ == Fade::None) {
        fade_ = Fade::ToRaw;
        fadeDone_ = 0;
        rawPosition_ = std::max<std::int64_t>(
            0, std::llround(lookupPosition(stretcherMap_, static_cast<double>(stretcherOutput_))));
    }
    if (fade_ != Fade::None && !canRead(rawPosition_ + static_cast<std::int64_t>(kBlock))) return false;

    const std::int64_t firstFrame = stretcherOutput_;
    if (!runStretcher(rate)) return false;
    double start = lookupPosition(stretcherMap_, static_cast<double>(firstFrame));
    double end = lookupPosition(stretcherMap_, static_cast<double>(firstFrame) + kBlock);

    if (fade_ != Fade::None) {
        for (std::size_t i = 0; i < kBlock; ++i) {
            const double progress = std::min(1.0, static_cast<double>(fadeDone_ + i + 1) / static_cast<double>(fadeLength_));
            float stretchedGain;
            float rawGain;
            if (fade_ == Fade::ToStretched) {  // the two signals are in phase here
                stretchedGain = static_cast<float>(progress);
                rawGain = 1.0f - stretchedGain;
            } else {                           // phases have wandered: keep constant power
                rawGain = static_cast<float>(std::sin(progress * kPi / 2));
                stretchedGain = static_cast<float>(std::cos(progress * kPi / 2));
                if (progress >= 1.0) { rawGain = 1.0f; stretchedGain = 0.0f; }
            }
            for (std::size_t c = 0; c < channels_; ++c) {
                float& sample = stretcherOut_[c][i];
                sample = sample * stretchedGain + input_.at(c, rawPosition_ + static_cast<std::int64_t>(i)) * rawGain;
            }
        }
        fadeDone_ += kBlock;
        rawPosition_ += static_cast<std::int64_t>(kBlock);
        if (fadeDone_ >= fadeLength_) {
            if (fade_ == Fade::ToRaw) {
                stretching_ = false;
                end = static_cast<double>(rawPosition_);
            }
            fade_ = Fade::None;
        }
    }
    commitBlock(stretcherOut_, start, end);

    prunePositions(stretcherMap_, stretcherOutput_ - 1);
    if (stretching_ && fade_ == Fade::None) rawPosition_ = fedInput_;
    return true;
}

// --- Stage B: resample ------------------------------------------------------------------------

void TempoPitchEngine::resampleFrame(double position, double cutoff, float* frame) const {
    const double reach = kZeroCrossings / cutoff;
    const auto first = static_cast<std::int64_t>(std::ceil(position - reach));
    const auto last = static_cast<std::int64_t>(std::floor(position + reach));
    double sums[8] = {};
    const double scale = cutoff * kKernelOversampling;
    for (std::int64_t i = first; i <= last; ++i) {
        const double x = std::abs(position - static_cast<double>(i)) * scale;
        const auto slot = static_cast<std::size_t>(x);
        if (slot >= static_cast<std::size_t>(kZeroCrossings * kKernelOversampling)) continue;
        const float t = static_cast<float>(x - static_cast<double>(slot));
        const float weight = kernel_[slot] + (kernel_[slot + 1] - kernel_[slot]) * t;
        for (std::size_t c = 0; c < channels_; ++c) sums[c] += weight * stretched_.at(c, i);
    }
    for (std::size_t c = 0; c < channels_; ++c) frame[c] = static_cast<float>(sums[c] * cutoff);
}

bool TempoPitchEngine::renderResampled(std::size_t frames) {
    outputMap_.emplace_back(resampledFrames_, lookupPosition(stretchedMap_, resamplePosition_));
    const std::int64_t startFrames = resampledFrames_;
    while (static_cast<std::size_t>(resampledFrames_ - startFrames) < frames) {
        const double whole = std::floor(resamplePosition_);
        const double fraction = resamplePosition_ - whole;
        const bool identity = targetPitch_ == 1.0 && pitch_ == 1.0 && fraction == 0.0;
        // Pitching up reads faster than real time, so everything above the new Nyquist must go.
        const double cutoff = pitch_ <= 1.0 ? 1.0 : (1.0 - std::min(0.05, (pitch_ - 1.0) * 0.5)) / pitch_;
        const std::int64_t reach = identity ? 1 : static_cast<std::int64_t>(std::ceil(kZeroCrossings / cutoff)) + 1;

        while (!stageAEnded_ && static_cast<std::int64_t>(whole) + reach > stretched_.end()) {
            if (!renderStretchStage()) break;
        }
        if (stageAEnded_) {
            if (resamplePosition_ >= static_cast<double>(stretched_.end())) {
                stageBEnded_ = true;
                break;
            }
        } else if (static_cast<std::int64_t>(whole) + reach > stretched_.end()) {
            break;
        }

        if (identity) {
            for (std::size_t c = 0; c < channels_; ++c) {
                frameScratch_[c] = stretched_.at(c, static_cast<std::int64_t>(whole));
            }
        } else {
            resampleFrame(resamplePosition_, cutoff, frameScratch_.data());
        }
        limitFrame(frameScratch_.data());
        ++resampledFrames_;

        if (pitch_ != targetPitch_) {
            pitch_ += (targetPitch_ - pitch_) * pitchGlide_;
            if (std::abs(pitch_ - targetPitch_) < 1e-5) pitch_ = targetPitch_;
        }
        if (targetPitch_ == 1.0 && pitch_ == 1.0 && !identity) {
            // Slide inaudibly onto the sample grid so playback becomes an exact copy again.
            const double toGrid = 1.0 - fraction;
            resamplePosition_ = toGrid <= 5e-4 ? whole + 2.0 : resamplePosition_ + 1.0 + 5e-4;
        } else {
            resamplePosition_ += pitch_;
        }
    }
    outputMap_.emplace_back(resampledFrames_, lookupPosition(stretchedMap_, resamplePosition_));
    if (outputMap_.size() >= 2 && outputMap_[outputMap_.size() - 2].first == resampledFrames_) {
        outputMap_.pop_back();
        if (outputMap_.size() >= 2 && outputMap_[outputMap_.size() - 2].first == resampledFrames_) {
            outputMap_.pop_back();
        }
    }

    if (stageBEnded_) {
        std::fill(frameScratch_.begin(), frameScratch_.end(), 0.0f);
        for (; limiterTailLeft_ > 0; --limiterTailLeft_) limitFrame(frameScratch_.data());
    }

    const auto slack = static_cast<std::size_t>(sampleRate_ / 2);
    const auto oldest = static_cast<std::int64_t>(resamplePosition_) - 128;
    stretched_.discardBefore(oldest, slack);
    prunePositions(stretchedMap_, oldest);
    // Enough history to engage the stretcher at any ratio from here.
    const double worstLead = 6.5 * stretcher_.outputLatency() + stretcher_.blockSamples() + stretcher_.intervalSamples();
    const std::int64_t position = std::min(
        rawPosition_, static_cast<std::int64_t>(lookupPosition(stretchedMap_, resamplePosition_)));
    input_.discardBefore(position - static_cast<std::int64_t>(worstLead), slack);
    return resampledFrames_ > startFrames || stageBEnded_;
}

// --- Stage C: limiter -------------------------------------------------------------------------

void TempoPitchEngine::limitFrame(const float* frame) {
    // Shifting partials against each other raises peaks even though loudness is unchanged. Hot
    // masters would clip, so duck smoothly ahead of each over instead.
    float peak = 0.0f;
    for (std::size_t c = 0; c < channels_; ++c) peak = std::max(peak, std::abs(frame[c]));
    const float wanted = peak > 1.0f ? 1.0f / peak : 1.0f;

    while (!gainMinimum_.empty() && gainMinimum_.back().second >= wanted) gainMinimum_.pop_back();
    gainMinimum_.emplace_back(limiterClock_, wanted);
    while (gainMinimum_.front().first <= limiterClock_ - static_cast<std::int64_t>(lookahead_) - 1) {
        gainMinimum_.pop_front();
    }
    const float held = gainMinimum_.front().second;
    if (held < releasedGain_) {
        releasedGain_ = held;
    } else if (releasedGain_ < 1.0f) {
        releasedGain_ += (held - releasedGain_) * releaseCoefficient_;
        if (releasedGain_ > 0.99999f) releasedGain_ = 1.0f;
    }

    smoothingSum_ += static_cast<double>(releasedGain_) - static_cast<double>(smoothing_[ringIndex_]);
    smoothing_[ringIndex_] = releasedGain_;
    const float gain = static_cast<float>(std::min(1.0, smoothingSum_ / static_cast<double>(lookahead_)));

    float* delayed = delay_.data() + ringIndex_ * channels_;
    const bool primed = limiterClock_ >= static_cast<std::int64_t>(lookahead_);
    for (std::size_t c = 0; c < channels_; ++c) {
        if (primed) ready_.push_back(delayed[c] * gain);
        delayed[c] = frame[c];
    }
    ringIndex_ = (ringIndex_ + 1) % lookahead_;
    ++limiterClock_;
}

// --- Output -----------------------------------------------------------------------------------

std::size_t TempoPitchEngine::ensureReady(std::size_t frames) {
    std::size_t available = ready_.size() / channels_ - readyOffset_;
    while (available < frames && !stageBEnded_) {
        if (!renderResampled(frames - available)) break;
        available = ready_.size() / channels_ - readyOffset_;
    }
    return std::min(available, frames);
}

void TempoPitchEngine::consumeReady(std::size_t frames) {
    readyOffset_ += frames;
    outputRead_ += static_cast<std::int64_t>(frames);
    if (readyOffset_ * channels_ >= ready_.size()) {
        ready_.clear();
        readyOffset_ = 0;
    } else if (readyOffset_ > 65536) {
        ready_.erase(ready_.begin(), ready_.begin() + static_cast<std::ptrdiff_t>(readyOffset_ * channels_));
        readyOffset_ = 0;
    }
    prunePositions(outputMap_, outputRead_);
}

std::size_t TempoPitchEngine::readInt16(std::int16_t* interleaved, std::size_t maxFrames) {
    const std::size_t frames = ensureReady(maxFrames);
    const float* source = ready_.data() + readyOffset_ * channels_;
    for (std::size_t i = 0; i < frames * channels_; ++i) {
        const float scaled = std::clamp(source[i] * 32768.0f, -32768.0f, 32767.0f);
        interleaved[i] = static_cast<std::int16_t>(std::lrintf(scaled));
    }
    consumeReady(frames);
    return frames;
}

std::size_t TempoPitchEngine::readFloat(float* interleaved, std::size_t maxFrames) {
    const std::size_t frames = ensureReady(maxFrames);
    std::copy_n(ready_.data() + readyOffset_ * channels_, frames * channels_, interleaved);
    consumeReady(frames);
    return frames;
}

double TempoPitchEngine::inputPosition() const {
    if (outputMap_.empty()) return 0.0;
    const double position = lookupPosition(outputMap_, static_cast<double>(outputRead_));
    return std::clamp(position, 0.0, static_cast<double>(input_.end()));
}

// --- Two-pass chain ---------------------------------------------------------------------------

TempoPitchChain::TempoPitchChain(int channels, int sampleRate)
    : first_(channels, sampleRate), second_(channels, sampleRate) {
    scratch_.resize(2048 * static_cast<std::size_t>(first_.channels()));
}

void TempoPitchChain::setParameters(double speed, double pitch) {
    const double safeSpeed = sanitiseRate(speed);
    const double safePitch = sanitiseRate(pitch);
    const double rate = safeSpeed / safePitch;
    const double firstRate = rate < 0.5 ? std::max(0.5, 2.0 * rate) : 1.0;
    first_.setParameters(firstRate, 1.0);
    second_.setParameters(safeSpeed / firstRate, safePitch);
}

void TempoPitchChain::reset() {
    first_.reset();
    second_.reset();
    firstMap_.clear();
    firstOutput_ = 0;
}

void TempoPitchChain::pump(bool ended) {
    const std::size_t capacity = scratch_.size() / static_cast<std::size_t>(first_.channels());
    if (firstMap_.empty()) firstMap_.emplace_back(0, 0.0);
    while (const std::size_t frames = first_.readFloat(scratch_.data(), capacity)) {
        second_.writeFloat(scratch_.data(), frames);
        firstOutput_ += static_cast<std::int64_t>(frames);
        firstMap_.emplace_back(firstOutput_, first_.inputPosition());
    }
    if (ended) second_.endInput();
    prunePositions(firstMap_, static_cast<std::int64_t>(second_.inputPosition()) - 1);
}

void TempoPitchChain::writeInt16(const std::int16_t* interleaved, std::size_t frames) {
    first_.writeInt16(interleaved, frames);
    pump(false);
}

void TempoPitchChain::writeFloat(const float* interleaved, std::size_t frames) {
    first_.writeFloat(interleaved, frames);
    pump(false);
}

void TempoPitchChain::endInput() {
    first_.endInput();
    pump(true);
}

std::size_t TempoPitchChain::readInt16(std::int16_t* interleaved, std::size_t maxFrames) {
    return second_.readInt16(interleaved, maxFrames);
}

std::size_t TempoPitchChain::readFloat(float* interleaved, std::size_t maxFrames) {
    return second_.readFloat(interleaved, maxFrames);
}

double TempoPitchChain::inputPosition() const {
    return lookupPosition(firstMap_, second_.inputPosition());
}

}  // namespace zeromix
