/*
 * Copyright (C) 2026 Damirusnik
 * Copyright (C) 2026 BBQ-MAN (Kelvinscope+ changes)
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * Starts the FLIR ONE (09cb:1996) and writes what its frame endpoint (0x85) delivers to
 * stdout, entirely through IOKit, in one process, without ever closing an interface.
 *
 * Why not libusb plus flir_ctl: the camera takes SET_INTERFACE as its start/stop command.
 * flir_ctl sent the start request through interface 2 and then closed the interface, and
 * on the way out the IOKit stack sets it back to its default alternate setting - which
 * the camera reads as "stop". Afterwards 0x85 and 0x83 answered EIO and then STALL, and
 * even CLEAR_HALT was refused. Here the interfaces stay open for the whole run.
 *
 *   flir_stream <telemetry-file> <seconds> [debug [i|d]]
 *
 * Frames (raw EP 0x85 bytes, as on Android) go to stdout; what arrives on EP 0x81 goes
 * to <telemetry-file>; with "debug", one line per step goes to stderr. Never sends
 * anything to interface 0. Build: build.sh.
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include <IOKit/IOKitLib.h>
#include <IOKit/IOCFPlugIn.h>
#include <IOKit/usb/IOUSBLib.h>
#include <CoreFoundation/CoreFoundation.h>

static int debug = 0;
#define DBG(...) do { if (debug) { fprintf(stderr, "[stream] " __VA_ARGS__); fputc('\n', stderr); } } while (0)

typedef struct {
    IOUSBInterfaceInterface190 **intf;
    UInt8 pipe81, pipe83, pipe85;   /* pipe references of the endpoints, 0 if absent */
} Iface;

static void put(CFMutableDictionaryRef d, CFStringRef key, int value) {
    CFNumberRef n = CFNumberCreate(kCFAllocatorDefault, kCFNumberSInt32Type, &value);
    CFDictionarySetValue(d, key, n);
    CFRelease(n);
}

static double now(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec + t.tv_nsec / 1e9;
}

/* Opens interface [number] and finds which pipe reference each of our endpoints has. */
static int open_interface(IOUSBDeviceInterface **dev, int number, Iface *out) {
    IOUSBFindInterfaceRequest find = {kIOUSBFindInterfaceDontCare, kIOUSBFindInterfaceDontCare,
                                      kIOUSBFindInterfaceDontCare, kIOUSBFindInterfaceDontCare};
    io_iterator_t it;
    if ((*dev)->CreateInterfaceIterator(dev, &find, &it) != kIOReturnSuccess) return 0;
    io_service_t svc;
    while ((svc = IOIteratorNext(it))) {
        IOCFPlugInInterface **plug = NULL;
        SInt32 score;
        IOCreatePlugInInterfaceForService(svc, kIOUSBInterfaceUserClientTypeID, kIOCFPlugInInterfaceID, &plug, &score);
        IOObjectRelease(svc);
        if (!plug) continue;
        IOUSBInterfaceInterface190 **intf = NULL;
        (*plug)->QueryInterface(plug, CFUUIDGetUUIDBytes(kIOUSBInterfaceInterfaceID190), (LPVOID *)&intf);
        (*plug)->Release(plug);
        UInt8 n = 255;
        if (intf && (*intf)->GetInterfaceNumber(intf, &n) == kIOReturnSuccess && n == number) {
            IOReturn kr = (*intf)->USBInterfaceOpenSeize(intf);
            IOObjectRelease(it);
            if (kr != kIOReturnSuccess) { DBG("interface %d open failed 0x%x", number, kr); return 0; }
            out->intf = intf;
            UInt8 count = 0;
            (*intf)->GetNumEndpoints(intf, &count);
            for (UInt8 pipe = 1; pipe <= count; pipe++) {
                UInt8 dir, num, type, interval;
                UInt16 maxpkt;
                if ((*intf)->GetPipeProperties(intf, pipe, &dir, &num, &type, &maxpkt, &interval) != kIOReturnSuccess) continue;
                UInt8 address = num | (dir == kUSBIn ? 0x80 : 0);
                DBG("interface %d pipe %d = endpoint 0x%02x (max packet %d)", number, pipe, address, maxpkt);
                if (address == 0x81) out->pipe81 = pipe;
                if (address == 0x83) out->pipe83 = pipe;
                if (address == 0x85) out->pipe85 = pipe;
            }
            return 1;
        }
        if (intf) (*intf)->Release(intf);
    }
    IOObjectRelease(it);
    return 0;
}

/* 'i': through the interface's control pipe; 'd': through the device, which IOKit allows for an
 * interface-recipient request once that interface is open (it refuses it while none is). */
static char via = 'i';
static IOUSBDeviceInterface **device;

static IOReturn request(Iface *f, int value, int index, int length) {
    UInt8 zeros[8] = {0};
    IOUSBDevRequest req = {0x01, 0x0B, (UInt16)value, (UInt16)index, (UInt16)length, length ? zeros : NULL, 0};
    IOReturn kr = via == 'd' ? (*device)->DeviceRequest(device, &req) : (*f->intf)->ControlRequest(f->intf, 0, &req);
    DBG("SET_INTERFACE value=%d index=%d len=%d via %c -> 0x%x", value, index, length, via, kr);
    return kr;
}

static IOReturn read_pipe(Iface *f, UInt8 pipe, void *buf, UInt32 *size, UInt32 timeout_ms) {
    if (!pipe) return kIOReturnNoDevice;
    return (*f->intf)->ReadPipeTO(f->intf, pipe, buf, size, timeout_ms, timeout_ms);
}

int main(int argc, char **argv) {
    if (argc < 3) { fprintf(stderr, "usage: %s telemetry-file seconds [debug]\n", argv[0]); return 2; }
    debug = argc > 3;
    if (argc > 4) via = argv[4][0];
    double seconds = atof(argv[2]);
    FILE *tele = fopen(argv[1], "wb");
    if (!tele) { perror("telemetry file"); return 2; }

    CFMutableDictionaryRef match = IOServiceMatching("IOUSBHostDevice");
    put(match, CFSTR("idVendor"), 0x09CB);
    put(match, CFSTR("idProduct"), 0x1996);
    io_service_t service = IOServiceGetMatchingService(kIOMainPortDefault, match);
    if (!service) { fprintf(stderr, "FLIR ONE not found\n"); return 3; }
    IOCFPlugInInterface **plug = NULL;
    SInt32 score = 0;
    if (IOCreatePlugInInterfaceForService(service, kIOUSBDeviceUserClientTypeID, kIOCFPlugInInterfaceID, &plug, &score) != KERN_SUCCESS || !plug) {
        fprintf(stderr, "no plug-in for the device\n");
        return 4;
    }
    IOObjectRelease(service);
    IOUSBDeviceInterface **dev = NULL;
    (*plug)->QueryInterface(plug, CFUUIDGetUUIDBytes(kIOUSBDeviceInterfaceID), (LPVOID *)&dev);
    (*plug)->Release(plug);
    if (!dev) return 5;
    device = dev;
    IOReturn kr = (*dev)->USBDeviceOpenSeize(dev);
    DBG("device open 0x%x", kr);
    if (kr != kIOReturnSuccess) return 6;
    UInt8 config = 0;
    (*dev)->GetConfiguration(dev, &config);
    DBG("configuration %d", config);
    if (config != 3) {
        IOUSBConfigurationDescriptorPtr cd;
        if ((*dev)->GetConfigurationDescriptorPtr(dev, 2, &cd) == kIOReturnSuccess) {
            kr = (*dev)->SetConfiguration(dev, cd->bConfigurationValue);
            DBG("SetConfiguration(%d) 0x%x", cd->bConfigurationValue, kr);
        }
    }

    Iface i0 = {0}, i1 = {0}, i2 = {0};
    if (!open_interface(dev, 0, &i0) || !open_interface(dev, 1, &i1) || !open_interface(dev, 2, &i2)) {
        fprintf(stderr, "could not open the interfaces\n");
        return 7;
    }
    /* Only reads on interface 0 (0x81); no request is ever sent to it. */
    static UInt8 buf[65536];
    UInt32 size;

    request(&i2, 0, 2, 0);          /* stop frames */
    request(&i1, 0, 1, 0);          /* stop fileio */
    request(&i1, 1, 1, 0);          /* start fileio */
    double t0 = now();
    int sled = 0;
    while (now() - t0 < 2.0 && !sled) {
        size = sizeof buf;
        kr = read_pipe(&i0, i0.pipe81, buf, &size, 100);
        if (kr == kIOReturnSuccess && size) {
            fwrite(buf, 1, size, tele);
            sled = memmem(buf, size, "sledInformation", 15) != NULL;
            DBG("EP 0x81: %u bytes%s", (unsigned)size, sled ? " (sledInformation)" : "");
        } else {
            DBG("EP 0x81 read: 0x%x", kr);
        }
    }
    fflush(tele);
    if (debug) {
        UInt8 n2 = 99, n1 = 99;
        (*i2.intf)->GetNumEndpoints(i2.intf, &n2);
        (*i1.intf)->GetNumEndpoints(i1.intf, &n1);
        DBG("before start: interface 2 has %d endpoints, interface 1 has %d", n2, n1);
        size = sizeof buf;
        kr = read_pipe(&i2, i2.pipe85, buf, &size, 300);
        DBG("probe read of EP 0x85 before start: 0x%x (%u bytes)", kr, (unsigned)size);
    }
    request(&i2, getenv("FLIR_VALUE") ? (int)strtol(getenv("FLIR_VALUE"), NULL, 0) : 1,
            getenv("FLIR_INDEX") ? (int)strtol(getenv("FLIR_INDEX"), NULL, 0) : 2, 2);          /* start frames */
    if (debug) {
        UInt8 n2 = 99, n1 = 99;
        (*i2.intf)->GetNumEndpoints(i2.intf, &n2);
        (*i1.intf)->GetNumEndpoints(i1.intf, &n1);
        DBG("after start: interface 2 has %d endpoints, interface 1 has %d", n2, n1);
        for (UInt8 pipe = 0; pipe <= 3; pipe++) {
            UInt8 dir, num, type, interval;
            UInt16 maxpkt;
            IOReturn pk = (*i2.intf)->GetPipeProperties(i2.intf, pipe, &dir, &num, &type, &maxpkt, &interval);
            DBG("after start: interface 2 pipe %d properties -> 0x%x (endpoint %d)", pipe, pk, pk == kIOReturnSuccess ? num : -1);
        }
        UInt8 alt = 99;
        DBG("GetAlternateSetting? interface 2: 0x%x", (*i2.intf)->GetInterfaceNumber(i2.intf, &alt));
    }

    if (getenv("FLIR_REALT")) {
        /* Experiment: put the kernel's view back to alternate setting 0 and see whether data still comes. */
        IOReturn ka = (*i2.intf)->SetAlternateInterface(i2.intf, 0);
        UInt8 count = 0;
        (*i2.intf)->GetNumEndpoints(i2.intf, &count);
        DBG("SetAlternateInterface(2, 0) -> 0x%x, endpoints %d", ka, count);
        for (UInt8 pipe = 1; pipe <= count; pipe++) {
            UInt8 dir, num, type, interval;
            UInt16 maxpkt;
            if ((*i2.intf)->GetPipeProperties(i2.intf, pipe, &dir, &num, &type, &maxpkt, &interval) == kIOReturnSuccess && (num | (dir == kUSBIn ? 0x80 : 0)) == 0x85)
                i2.pipe85 = pipe;
        }
    }
    t0 = now();
    unsigned long total = 0, reads = 0;
    while (now() - t0 < seconds) {
        size = sizeof buf;
        kr = read_pipe(&i2, i2.pipe85, buf, &size, 200);
        reads++;
        if (kr == kIOReturnSuccess && size) {
            total += size;
            if (fwrite(buf, 1, size, stdout) != size) break;
            fflush(stdout);
        } else if (kr != kIOReturnSuccess && kr != kIOReturnTimeout) {
            if (reads <= 5 || reads % 50 == 0) DBG("EP 0x85 read #%lu: 0x%x", reads, kr);
            (*i2.intf)->ClearPipeStallBothEnds(i2.intf, i2.pipe85);
        } else if (reads <= 3) {
            DBG("EP 0x85 read #%lu: timeout", reads);
        }
        /* The camera expects its other endpoints polled while it streams. */
        for (int k = 0; k < 2; k++) {
            size = sizeof buf;
            Iface *f = k ? &i1 : &i0;
            if (read_pipe(f, k ? f->pipe83 : f->pipe81, buf, &size, 2) == kIOReturnSuccess && size && k == 0) {
                fwrite(buf, 1, size, tele);
            }
        }
    }
    DBG("done: %lu reads, %lu bytes from EP 0x85", reads, total);
    request(&i2, 0, 2, 0);
    request(&i1, 0, 1, 0);
    fclose(tele);
    return total ? 0 : 9;
}
