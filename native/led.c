// SPDX-License-Identifier: Apache-2.0
// Interoperability facts: davidcoulson/kiosk-satellite issue #494 and
// maxlyth/ha-paneld's vendor protocol research. No vendor code is included.
// The adwdev sysfs nodes are the adw-rk3288-control (adwinit) driver's, as
// reported in davidcoulson/kiosk-satellite-rockchip-led-control issue #2.
#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <sys/ioctl.h>
#include <unistd.h>

static int open_led(void) {
    int fd;
    do { fd = open("/dev/ledjni", O_RDWR | O_CLOEXEC | O_NOCTTY); }
    while (fd < 0 && errno == EINTR);
    return fd;
}

JNIEXPORT jint JNICALL
Java_me_jxl_kiosk_plugins_rockchip_NativeLed_probe(JNIEnv *env, jclass cls) {
    (void)env; (void)cls;
    int fd = open_led();
    if (fd < 0) return -errno;
    close(fd);
    return 0;
}

JNIEXPORT jint JNICALL
Java_me_jxl_kiosk_plugins_rockchip_NativeLed_write(JNIEnv *env, jclass cls, jint red, jint green, jint blue) {
    (void)env; (void)cls;
    if (red < 0 || red > 255 || green < 0 || green > 255 || blue < 0 || blue > 255) return -EINVAL;
    int fd = open_led();
    if (fd < 0) return -errno;
    const unsigned long requests[] = {0xa1, 0xa2, 0xa3};
    const unsigned long values[] = {(unsigned long)red, (unsigned long)green, (unsigned long)blue};
    int error = 0;
    for (int i = 0; i < 3; ++i) {
        if (ioctl(fd, requests[i], values[i]) < 0) { error = -errno; break; }
    }
    if (error) ioctl(fd, 0x99, 0UL);
    close(fd);
    return error;
}

JNIEXPORT jint JNICALL
Java_me_jxl_kiosk_plugins_rockchip_NativeLed_off(JNIEnv *env, jclass cls) {
    (void)env; (void)cls;
    int fd = open_led();
    if (fd < 0) return -errno;
    int result = ioctl(fd, 0x99, 0UL) < 0 ? -errno : 0;
    close(fd);
    return result;
}

/*
 * adwdev panels (RK3566 wall panels with the adw-rk3288-control driver).
 * Each colour is a separate binary sysfs node taking 0 or 1, and the three
 * combine for mixed colours. The paths are fixed here, never taken from
 * settings, so neither this process nor the root helper writes anywhere else.
 *
 * Nodes are opened O_WRONLY without O_CREAT: a missing node must stay
 * missing, never become a stray file (see 0.2.4's changelog for what a
 * stray file in /dev cost). A node that is absent is skipped, so a panel
 * that wires only two colours still works; only "no node at all" is an
 * error, reported as -ENOENT like a missing /dev/ledjni.
 */
static const char *const ADW_NODES[3] = {
    "/sys/devices/virtual/adw/adwdev/adwred",
    "/sys/devices/virtual/adw/adwdev/adwgreen",
    "/sys/devices/virtual/adw/adwdev/adwblue",
};

static int open_adw(int channel) {
    int fd;
    do { fd = open(ADW_NODES[channel], O_WRONLY | O_CLOEXEC | O_NOCTTY); }
    while (fd < 0 && errno == EINTR);
    return fd;
}

static int adw_absent(int error) { return error == ENOENT || error == ENOTDIR; }

/* 0 written, 1 node absent and skipped, -errno on failure. */
static int write_adw(int channel, int on) {
    int fd = open_adw(channel);
    if (fd < 0) return adw_absent(errno) ? 1 : -errno;
    const char *value = on ? "1\n" : "0\n";
    ssize_t written;
    do { written = write(fd, value, 2); }
    while (written < 0 && errno == EINTR);
    int result = written == 2 ? 0 : written < 0 ? -errno : -EIO;
    close(fd);
    return result;
}

JNIEXPORT jint JNICALL
Java_me_jxl_kiosk_plugins_rockchip_NativeLed_adwProbe(JNIEnv *env, jclass cls) {
    (void)env; (void)cls;
    int present = 0, error = 0;
    for (int i = 0; i < 3; ++i) {
        int fd = open_adw(i);
        if (fd >= 0) { close(fd); present++; }
        else if (!adw_absent(errno) && !error) error = -errno;
    }
    if (error) return error;
    return present ? 0 : -ENOENT;
}

JNIEXPORT jint JNICALL
Java_me_jxl_kiosk_plugins_rockchip_NativeLed_adwWrite(JNIEnv *env, jclass cls, jint red, jint green, jint blue) {
    (void)env; (void)cls;
    const int values[] = {red, green, blue};
    for (int i = 0; i < 3; ++i) if (values[i] != 0 && values[i] != 1) return -EINVAL;
    int written = 0, error = 0;
    for (int i = 0; i < 3; ++i) {
        int result = write_adw(i, values[i]);
        if (result < 0) { error = result; break; }
        if (result == 0) written++;
    }
    if (error) { for (int i = 0; i < 3; ++i) write_adw(i, 0); return error; }
    return written ? 0 : -ENOENT;
}
