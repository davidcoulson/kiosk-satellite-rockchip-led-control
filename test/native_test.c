// SPDX-License-Identifier: Apache-2.0
#include <assert.h>
#include <stdarg.h>
#include <string.h>
#include <fcntl.h>
#include <unistd.h>
#include <sys/ioctl.h>
#include <errno.h>
static int opens, closes, calls, fail_request;
static unsigned long requests[8], values[8];
// adwdev fakes: fds 20..22 are adwred, adwgreen, adwblue. adw_errno[i] makes
// that node's open fail with the given errno (ENOENT = node absent).
static const char *const adw_paths[3]={
    "/sys/devices/virtual/adw/adwdev/adwred",
    "/sys/devices/virtual/adw/adwdev/adwgreen",
    "/sys/devices/virtual/adw/adwdev/adwblue",
};
static int adw_errno[3], adw_writes;
static char adw_last[3][4];
static int fake_open(const char *path,int flags,...) {
    for(int i=0;i<3;i++) if(strcmp(path,adw_paths[i])==0) {
        // Never O_CREAT: a missing sysfs node must not turn into a stray file.
        assert((flags&O_ACCMODE)==O_WRONLY);assert(!(flags&O_CREAT));assert(!(flags&O_TRUNC));
        if(adw_errno[i]){errno=adw_errno[i];return -1;}
        opens++;return 20+i;
    }
    assert(strcmp(path,"/dev/ledjni")==0);assert((flags&O_ACCMODE)==O_RDWR);opens++;return 9;
}
static int fake_close(int fd){assert(fd==9||(fd>=20&&fd<=22));closes++;return 0;}
static ssize_t fake_write(int fd,const void *buffer,size_t size) {
    assert(fd>=20&&fd<=22);assert(size==2);
    memcpy(adw_last[fd-20],buffer,size);adw_last[fd-20][2]=0;adw_writes++;return (ssize_t)size;
}
static int fake_ioctl(int fd,unsigned long request,...) {
    assert(fd==9);va_list args;va_start(args,request);unsigned long value=va_arg(args,unsigned long);va_end(args);
    requests[calls]=request;values[calls++]=value;
    if((int)request==fail_request){errno=EACCES;return -1;}return 0;
}
#define open fake_open
#define close fake_close
#define ioctl fake_ioctl
#define write fake_write
#include "../native/led.c"
#undef write
static void adw_reset(void){memset(adw_errno,0,sizeof adw_errno);memset(adw_last,0,sizeof adw_last);adw_writes=0;}
int main(void){
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_probe(0,0)==0);assert(calls==0);
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_write(0,0,15,7,0)==0);
    assert(calls==3&&requests[0]==0xa1&&requests[1]==0xa2&&requests[2]==0xa3);
    assert(values[0]==15&&values[1]==7&&values[2]==0);calls=0;
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_write(0,0,256,0,0)==-EINVAL);assert(calls==0);
    fail_request=0xa2;assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_write(0,0,1,2,3)==-EACCES);
    assert(calls==3&&requests[2]==0x99);calls=0;fail_request=0;
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_off(0,0)==0);assert(requests[0]==0x99&&values[0]==0);

    // adwdev: all three nodes present.
    adw_reset();
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_adwProbe(0,0)==0);assert(adw_writes==0);
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_adwWrite(0,0,1,0,1)==0);
    assert(adw_writes==3&&!strcmp(adw_last[0],"1\n")&&!strcmp(adw_last[1],"0\n")&&!strcmp(adw_last[2],"1\n"));
    // Only 0 and 1 are valid, and a bad value touches no node.
    adw_writes=0;assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_adwWrite(0,0,2,0,0)==-EINVAL);assert(adw_writes==0);
    // A missing colour node is skipped, not an error.
    adw_reset();adw_errno[2]=ENOENT;
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_adwProbe(0,0)==0);
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_adwWrite(0,0,1,1,1)==0);assert(adw_writes==2);
    // No adwdev nodes at all reads like a missing /dev/ledjni.
    adw_reset();adw_errno[0]=adw_errno[1]=adw_errno[2]=ENOENT;
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_adwProbe(0,0)==-ENOENT);
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_adwWrite(0,0,1,0,0)==-ENOENT);assert(adw_writes==0);
    adw_errno[0]=adw_errno[1]=adw_errno[2]=ENOTDIR;
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_adwProbe(0,0)==-ENOENT);
    // A node that exists but is denied fails the probe, and a failed write turns the rest off.
    adw_reset();adw_errno[1]=EACCES;
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_adwProbe(0,0)==-EACCES);
    assert(Java_me_jxl_kiosk_plugins_rockchip_NativeLed_adwWrite(0,0,1,1,1)==-EACCES);
    assert(!strcmp(adw_last[0],"0\n")&&!strcmp(adw_last[2],"0\n"));

    assert(opens==closes);return 0;
}
