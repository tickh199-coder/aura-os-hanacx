// Host test for the USB audio descriptor parser: builds a UAC2 DAC descriptor with a PCM 24-bit alternate (async + feedback)
// and a raw-DSD alternate, then checks what parse() reports.
#include "../usb_audio.hpp"
#include <cassert>
#include <cstdio>
using Bytes = std::vector<uint8_t>;
static void add(Bytes& b, std::initializer_list<int> v) { for (int x : v) b.push_back((uint8_t)x); }
static void iface(Bytes& b, int n, int alt, int eps, int cls, int sub, int proto) { add(b, {9, 4, n, alt, eps, cls, sub, proto, 0}); }
static void asGeneral(Bytes& b, uint32_t fmts, int ch) { add(b, {16, 0x24, 1, 1, 0, 1, int(fmts & 255), int((fmts >> 8) & 255), int((fmts >> 16) & 255), int(fmts >> 24), ch, 3, 0, 0, 0, 0}); }
static void fmtType(Bytes& b, int slot, int bits) { add(b, {6, 0x24, 2, 1, slot, bits}); }
static void epOut(Bytes& b, int mps) { add(b, {7, 5, 0x01, 0x05, mps & 255, mps >> 8, 1}); add(b, {8, 0x25, 1, 0, 0, 0, 0, 0}); }
static void epFb(Bytes& b) { add(b, {7, 5, 0x81, 0x11, 4, 0, 4}); }
int main() {
    Bytes d;
    add(d, {18, 1, 0, 2, 0, 0, 0, 64, 0x34, 0x12, 0x78, 0x56, 0, 1, 1, 2, 3, 1});     // device: usb 2.00, vid 1234 pid 5678
    add(d, {9, 2, 0, 0, 3, 1, 0, 0x80, 50});
    iface(d, 0, 0, 0, 1, 1, 0x20);
    add(d, {9, 0x24, 1, 0, 2, 1, 0, 0, 0});                                              // HEADER bcdADC 2.00
    add(d, {8, 0x24, 0x0A, 5, 3, 7, 0, 0});                                              // CLOCK_SOURCE id 5
    iface(d, 1, 0, 0, 1, 2, 0x20);
    iface(d, 1, 1, 2, 1, 2, 0x20); asGeneral(d, 1, 2); fmtType(d, 4, 24); epOut(d, 512); epFb(d);   // PCM 24-in-32, async + feedback
    iface(d, 1, 2, 2, 1, 2, 0x20); asGeneral(d, 0x80000000u, 2); fmtType(d, 4, 32); epOut(d, 512); epFb(d);  // raw DSD
    auto info = hx::usb::parse(d.data(), d.size());
    printf("%s", hx::usb::describe(info).c_str());
    assert(info.uac == 2 && info.clockId == 5 && info.acIface == 0 && info.vid == 0x1234 && info.pid == 0x5678);
    assert(info.alts.size() == 2);
    const auto& a = info.alts[0];
    assert(a.iface == 1 && a.alt == 1 && a.pcm && !a.dsdRaw && a.subslot == 4 && a.bits == 24 && a.channels == 2);
    assert(a.ep == 0x01 && a.maxPkt == 512 && a.syncType == 1 && a.fbEp == 0x81 && a.fbMaxPkt == 4);
    assert(info.alts[1].dsdRaw && !info.alts[1].pcm && info.alts[1].alt == 2);
    assert(info.ifaces.size() == 2);
    hx::usb::Alt r; r.rates = {44100, 176400}; assert(r.supports(176400) && !r.supports(48000));
    puts("usb descriptor parser OK");
}
