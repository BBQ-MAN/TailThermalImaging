/*
 * Copyright (C) 2026 Damirusnik
 * Copyright (C) 2026 BBQ-MAN (Kelvinscope+ changes)
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * Sends raw USB control requests to the FLIR ONE (09cb:1996) through IOKit.
 *
 * Why this exists: the camera takes "SET_INTERFACE value=1 index=2" as the command
 * that starts the video stream - it is not a real alternate setting. libusb on macOS
 * turns that request into a genuine SetAlternateInterface, which makes the kernel (and
 * libusb's endpoint cache) switch interface 2 to its second alternate setting, the one
 * with no endpoints, so 0x85 can no longer be read. IOUSBDeviceInterface::DeviceRequest
 * puts the bytes on the wire and leaves the interfaces' state alone.
 *
 *   flir_ctl [-i N] <bmRequestType> <bRequest> <wValue> <wIndex> <wLength> [<bmRequestType> ...]
 *
 * Numbers as C reads them (0x01). Groups of five may follow one another; a wLength above
 * 0 sends that many zero bytes, as the Android app does with its last request. Prints the
 * IOKit result of each. With -i N the requests go through interface N's control pipe
 * (IOUSBInterfaceInterface::ControlRequest) instead of the device's: IOKit refuses
 * interface-recipient requests on the device unless that interface is open.
 * Build: see build.sh.
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <IOKit/IOKitLib.h>
#include <IOKit/IOCFPlugIn.h>
#include <IOKit/usb/IOUSBLib.h>
#include <CoreFoundation/CoreFoundation.h>

static void put(CFMutableDictionaryRef d, CFStringRef key, int value) {
    CFNumberRef n = CFNumberCreate(kCFAllocatorDefault, kCFNumberSInt32Type, &value);
    CFDictionarySetValue(d, key, n);
    CFRelease(n);
}

/* The interface [number] of the camera, opened, or NULL. */
static IOUSBInterfaceInterface **open_interface(IOUSBDeviceInterface **dev, int number) {
    IOUSBFindInterfaceRequest find = {kIOUSBFindInterfaceDontCare, kIOUSBFindInterfaceDontCare,
                                      kIOUSBFindInterfaceDontCare, kIOUSBFindInterfaceDontCare};
    io_iterator_t it;
    if ((*dev)->CreateInterfaceIterator(dev, &find, &it) != kIOReturnSuccess) return NULL;
    io_service_t svc;
    while ((svc = IOIteratorNext(it))) {
        IOCFPlugInInterface **plug = NULL;
        SInt32 score;
        IOCreatePlugInInterfaceForService(svc, kIOUSBInterfaceUserClientTypeID, kIOCFPlugInInterfaceID, &plug, &score);
        IOObjectRelease(svc);
        if (!plug) continue;
        IOUSBInterfaceInterface **intf = NULL;
        (*plug)->QueryInterface(plug, CFUUIDGetUUIDBytes(kIOUSBInterfaceInterfaceID), (LPVOID *)&intf);
        (*plug)->Release(plug);
        UInt8 n = 255;
        if (intf && (*intf)->GetInterfaceNumber(intf, &n) == kIOReturnSuccess && n == number) {
            kern_return_t kr = (*intf)->USBInterfaceOpenSeize(intf);
            IOObjectRelease(it);
            if (kr == kIOReturnSuccess) return intf;
            fprintf(stderr, "interface open: 0x%x\n", kr);
            (*intf)->Release(intf);
            return NULL;
        }
        if (intf) (*intf)->Release(intf);
    }
    IOObjectRelease(it);
    return NULL;
}

int main(int argc, char **argv) {
    int iface = -1;
    if (argc > 2 && strcmp(argv[1], "-i") == 0) {
        iface = atoi(argv[2]);
        argv += 2;
        argc -= 2;
    }
    if (argc < 6 || (argc - 1) % 5 != 0) {
        fprintf(stderr, "usage: %s [-i N] bmRequestType bRequest wValue wIndex wLength [...]\n", argv[0]);
        return 2;
    }
    CFMutableDictionaryRef match = IOServiceMatching("IOUSBHostDevice");
    put(match, CFSTR("idVendor"), 0x09CB);
    put(match, CFSTR("idProduct"), 0x1996);
    io_service_t service = IOServiceGetMatchingService(kIOMainPortDefault, match);
    if (!service) {
        fprintf(stderr, "FLIR ONE not found\n");
        return 3;
    }
    IOCFPlugInInterface **plug = NULL;
    SInt32 score = 0;
    kern_return_t kr = IOCreatePlugInInterfaceForService(
        service, kIOUSBDeviceUserClientTypeID, kIOCFPlugInInterfaceID, &plug, &score);
    IOObjectRelease(service);
    if (kr != KERN_SUCCESS || !plug) {
        fprintf(stderr, "plug-in: 0x%x\n", kr);
        return 4;
    }
    IOUSBDeviceInterface **dev = NULL;
    (*plug)->QueryInterface(plug, CFUUIDGetUUIDBytes(kIOUSBDeviceInterfaceID), (LPVOID *)&dev);
    (*plug)->Release(plug);
    if (!dev) {
        fprintf(stderr, "no device interface\n");
        return 5;
    }
    kr = (*dev)->USBDeviceOpenSeize(dev);
    if (kr != kIOReturnSuccess) {
        fprintf(stderr, "open: 0x%x\n", kr);
        (*dev)->Release(dev);
        return 6;
    }
    IOUSBInterfaceInterface **intf = NULL;
    if (iface >= 0 && !(intf = open_interface(dev, iface))) {
        fprintf(stderr, "interface %d not found or not openable\n", iface);
        (*dev)->USBDeviceClose(dev);
        return 8;
    }
    int status = 0;
    for (int i = 1; i + 4 < argc + 0; i += 5) {
        UInt8 zeros[64] = {0};
        IOUSBDevRequest req;
        req.bmRequestType = (UInt8)strtol(argv[i], NULL, 0);
        req.bRequest = (UInt8)strtol(argv[i + 1], NULL, 0);
        req.wValue = (UInt16)strtol(argv[i + 2], NULL, 0);
        req.wIndex = (UInt16)strtol(argv[i + 3], NULL, 0);
        req.wLength = (UInt16)strtol(argv[i + 4], NULL, 0);
        if (req.wLength > sizeof zeros) req.wLength = sizeof zeros;
        req.pData = req.wLength ? zeros : NULL;
        kr = intf ? (*intf)->ControlRequest(intf, 0, &req) : (*dev)->DeviceRequest(dev, &req);
        printf("request %s %s %s %s %s -> 0x%x\n", argv[i], argv[i + 1], argv[i + 2], argv[i + 3], argv[i + 4], kr);
        if (kr != kIOReturnSuccess) status = 7;
    }
    if (intf) {
        (*intf)->USBInterfaceClose(intf);
        (*intf)->Release(intf);
    }
    (*dev)->USBDeviceClose(dev);
    (*dev)->Release(dev);
    return status;
}
