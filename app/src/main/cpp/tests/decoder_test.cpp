// Host test: each lossless fixture is a 24-bit stereo sine (L = 3000000*sin(0.05 i), R = -1500000*sin(0.05 i), 48 kHz, 4800 frames).
// ALAC, WavPack and AIFF must reproduce it exactly (within float rounding), seek must land on the right sample, and AAC-in-M4A must be refused.
#include "../native_decoder.hpp"
#include <fcntl.h>
#include <cstdio>
#include <cstdlib>
static int fails = 0;
#define CHECK(c, ...) do { if (!(c)) { ++fails; std::printf("FAIL %s:%d ", __FILE__, __LINE__); std::printf(__VA_ARGS__); std::printf("\n"); } } while (0)
static void lossless(const std::string& dir, const char* name, const char* kind) {
    const int fd = ::open((dir + "/" + name).c_str(), O_RDONLY);
    auto s = hx::openSource(fd);
    CHECK(s != nullptr, "%s did not open", name);
    if (!s) return;
    CHECK(std::string(s->kind()) == kind, "%s kind %s", name, s->kind());
    CHECK(s->rate() == 48000 && s->channels() == 2 && s->totalFrames() == 4800, "%s format %u/%u/%llu", name, s->rate(), s->channels(), (unsigned long long)s->totalFrames());
    std::vector<float> b(4800 * 2);
    size_t n = s->readStereo(b.data(), 4800), total = n;
    while (n > 0 && total < 4800) { n = s->readStereo(b.data() + total * 2, 4800 - total); total += n; }
    CHECK(total == 4800, "%s read %zu", name, total);
    double worst = 0;
    for (size_t i = 0; i < total; ++i) {
        worst = std::max(worst, std::fabs(b[i * 2] - 3000000.0 * std::sin(i * 0.05) / 8388608.0));
        worst = std::max(worst, std::fabs(b[i * 2 + 1] + 1500000.0 * std::sin(i * 0.05) / 8388608.0));
    }
    CHECK(worst < 2e-6, "%s max error %g", name, worst);
    CHECK(s->seek(3000), "%s seek", name);
    float t[4]; CHECK(s->readStereo(t, 2) == 2, "%s read after seek", name);
    CHECK(std::fabs(t[0] - 3000000.0 * std::sin(3000 * 0.05) / 8388608.0) < 2e-6, "%s seek position wrong: %f", name, t[0]);
    CHECK(s->position() == 3002, "%s position %llu", name, (unsigned long long)s->position());
    std::printf("ok %s\n", name);
}
int main(int argc, char** argv) {
    const std::string dir = argc > 1 ? argv[1] : "data";
    lossless(dir, "ref.m4a", "ALAC");
    lossless(dir, "ref.wv", "WavPack");
    lossless(dir, "ref.aiff", "AIFF");
    CHECK(hx::openSource(::open((dir + "/ref_aac.m4a").c_str(), O_RDONLY)) == nullptr, "AAC m4a must not open in the ALAC decoder");
    std::printf(fails ? "FAILED\n" : "all decoder tests passed\n");
    return fails ? 1 : 0;
}
