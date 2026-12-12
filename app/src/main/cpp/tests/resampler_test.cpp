// Host-side test for hx::StereoResamplingDeck.  Build: g++ -std=c++20 -O2 resampler_test.cpp -o resampler_test
#include "../resampler.hpp"
#include <cstdio>
#include <vector>
#include <complex>

using Deck = hx::StereoResamplingDeck<65536>;
static int g_fail = 0;
#define CHECK(c, ...) do { if (!(c)) { ++g_fail; std::printf("FAIL: " __VA_ARGS__); std::printf("\n"); } else { std::printf("ok:   " __VA_ARGS__); std::printf("\n"); } } while (0)

// Single-bin DFT magnitude (amplitude) of x at freq f (Hz) after removing nothing; Hann windowed.
static double amp_at(const std::vector<float>& x, size_t start, size_t n, double f, double fs) {
    std::complex<double> acc = 0; double wsum = 0;
    for (size_t i = 0; i < n; ++i) {
        const double w = 0.5 - 0.5 * std::cos(2 * M_PI * i / (n - 1));
        acc += w * x[start + i] * std::polar(1.0, -2 * M_PI * f * (start + i) / fs);
        wsum += w;
    }
    return 2.0 * std::abs(acc) / wsum;
}
static double db(double a) { return 20 * std::log10(a + 1e-12); }

static std::vector<float> run(uint32_t src_sr, uint32_t out_sr, const std::vector<std::pair<double,double>>& tones, double secs, size_t* underruns = nullptr) {
    static Deck deck;   // large; keep off the stack
    deck.clear();
    deck.setSourceRate(src_sr);
    const size_t n_src = static_cast<size_t>(src_sr * secs);
    std::vector<float> src(n_src * 2);
    for (size_t i = 0; i < n_src; ++i) {
        double v = 0;
        for (auto [f, a] : tones) v += a * std::sin(2 * M_PI * f * i / src_sr);
        src[i * 2] = src[i * 2 + 1] = static_cast<float>(v);
    }
    std::vector<float> out;
    size_t fed = 0, under = 0;
    std::vector<float> blk(192 * 2);
    // Interleave producer/consumer like the real app: producer keeps ring topped up.
    const size_t n_out = static_cast<size_t>(out_sr * secs) - 2000;
    while (out.size() / 2 < n_out) {
        while (fed < n_src) {
            const size_t chunk = std::min<size_t>(4096, n_src - fed);
            const size_t w = deck.writeInterleaved(std::span<const float>(src.data() + fed * 2, chunk * 2), chunk);
            fed += w;
            if (w < chunk) break;
        }
        if (fed == n_src) deck.endOfStream();
        under += deck.readResampled(blk.data(), 192, out_sr);
        out.insert(out.end(), blk.begin(), blk.end());
    }
    if (underruns) *underruns = under;
    std::vector<float> mono(out.size() / 2);
    for (size_t i = 0; i < mono.size(); ++i) mono[i] = out[i * 2];
    return mono;
}

int main() {
    // 1) 96k -> 48k: 1 kHz tone + 30 kHz ultrasonic tone (would alias to 18 kHz with naive decimation).
    {
        auto o = run(96000, 48000, {{1000, 0.5}, {30000, 0.5}}, 1.0);
        const size_t s = 8000, n = 32768;
        const double a1k = amp_at(o, s, n, 1000, 48000), alias = amp_at(o, s, n, 18000, 48000);
        std::printf("96k->48k: 1k=%.2f dB (ref -6.02), alias@18k=%.1f dB\n", db(a1k), db(alias));
        CHECK(std::fabs(db(a1k) + 6.02) < 0.2, "96k->48k passband gain within 0.2 dB");
        CHECK(db(alias) < -85, "96k->48k ultrasonic alias below -85 dB (naive decimation would be -6 dB)");
    }
    // 2) 192k -> 48k with ultrasonic noise-shaped content
    {
        auto o = run(192000, 48000, {{1000, 0.5}, {70000, 0.5}, {50000, 0.3}}, 1.0);
        const size_t s = 8000, n = 32768;
        double w = 0;
        for (double f : {22000.0 - 0, 20000.0, 14000.0, 2000.0, 7000.0}) w = std::max(w, amp_at(o, s, n, f, 48000));
        std::printf("192k->48k worst alias bin = %.1f dB\n", db(w));
        CHECK(db(w) < -85, "192k->48k alias products below -85 dB");
    }
    // 3) 44.1k -> 48k: a 10 kHz tone must stay a clean tone (check harmonic/spur floor + gain)
    {
        size_t under = 0;
        auto o = run(44100, 48000, {{10000, 0.5}}, 1.0, &under);
        const size_t s = 8000, n = 32768;
        const double a = amp_at(o, s, n, 10000, 48000);
        // total residual power excluding the tone bin region
        double tone_pow = 0, tot_pow = 0;
        for (size_t i = 0; i < n; ++i) tot_pow += o[s + i] * o[s + i];
        tone_pow = 0.5 * a * a * n / 2 * 1.0; (void)tone_pow;
        // Fit a sine by least squares and measure the residual SNR.
        double sc = 0, ss = 0, cc = 0, sx = 0, cx = 0;
        for (size_t i = 0; i < n; ++i) {
            const double t = 2 * M_PI * 10000.0 * (s + i) / 48000.0;
            const double si = std::sin(t), co = std::cos(t);
            sc += si * co; ss += si * si; cc += co * co; sx += si * o[s + i]; cx += co * o[s + i];
        }
        const double det = ss * cc - sc * sc;
        const double A = (sx * cc - cx * sc) / det, B = (cx * ss - sx * sc) / det;
        double res = 0, sig = 0;
        for (size_t i = 0; i < n; ++i) {
            const double t = 2 * M_PI * 10000.0 * (s + i) / 48000.0;
            const double fit = A * std::sin(t) + B * std::cos(t);
            res += (o[s + i] - fit) * (o[s + i] - fit); sig += fit * fit;
        }
        std::printf("44.1k->48k 10 kHz: gain=%.3f dB, SNR=%.1f dB, underruns=%zu\n", db(a) + 6.02, 10 * std::log10(sig / res), under);
        CHECK(std::fabs(db(a) + 6.02) < 0.3, "44.1k->48k 10 kHz gain within 0.3 dB");
        CHECK(10 * std::log10(sig / res) > 80, "44.1k->48k 10 kHz SNR > 80 dB (linear interp is ~ 45 dB)");
        CHECK(under == 0, "no underruns in steady state");
    }
    // 4) unity rate is bit-exact
    {
        static Deck d; d.clear(); d.setSourceRate(48000);
        std::vector<float> in(2 * 4000); for (size_t i = 0; i < 4000; ++i) { in[2*i] = std::sin(i * 0.01f); in[2*i+1] = std::cos(i * 0.013f); }
        d.writeInterleaved(in, 4000);
        std::vector<float> o(2 * 1000); d.readResampled(o.data(), 1000, 48000);
        bool exact = true; for (size_t i = 0; i < 1000; ++i) exact &= (o[2*i] == in[2*i] && o[2*i+1] == in[2*i+1]);
        CHECK(exact, "unity ratio passthrough is bit exact");
    }
    // 5) clear() drops stale audio and new material starts at its first sample
    {
        static Deck d; d.setSourceRate(48000);
        std::vector<float> a(2 * 2000, 0.9f); d.writeInterleaved(a, 2000);
        std::vector<float> o(2 * 100); d.readResampled(o.data(), 100, 48000);
        d.clear();
        std::vector<float> b(2 * 2000, -0.25f); d.writeInterleaved(b, 2000);
        d.readResampled(o.data(), 100, 48000);
        bool ok = true; for (size_t i = 0; i < 100; ++i) ok &= (o[2*i] == -0.25f);
        CHECK(ok, "after clear() only new material is heard (no stale replay)");
    }
    // 6) adaptive drift control keeps the fill level bounded with a 100 ppm faster producer
    {
        static Deck d; d.clear(); d.setSourceRate(48000);
        const size_t target = 2880;
        std::vector<float> blk(2 * 480, 0.1f), o(2 * 192);
        double carry = 0; size_t maxFill = 0, minFill = ~size_t(0), under = 0;
        for (int it = 0; it < 20000; ++it) {      // ~ 80 s of audio
            // producer writes 192 * 1.0005 frames per consumer block (500 ppm fast)
            carry += 192 * 1.0005; const size_t n = static_cast<size_t>(carry); carry -= n;
            d.writeInterleaved(std::span<const float>(blk.data(), std::min<size_t>(n, 480) * 2), std::min<size_t>(n, 480));
            under += d.readResampled(o.data(), 192, 48000, target);
            if (it > 3000) { maxFill = std::max(maxFill, d.bufferedFrames()); minFill = std::min(minFill, d.bufferedFrames()); }
        }
        std::printf("adaptive fill range after settle: %zu .. %zu (target %zu), underruns=%zu\n", minFill, maxFill, target, under);
        CHECK(maxFill < target * 2 && minFill > target / 2, "adaptive mode keeps fill within [0.5x, 2x] target under clock drift");
    }
    std::printf(g_fail ? "\n%d FAILURES\n" : "\nALL PASSED\n", g_fail);
    return g_fail ? 1 : 0;
}
