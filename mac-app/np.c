// What's playing on this Mac, from any app (Feishin, browsers, Spotify…), via the system's Now Playing.
// macOS lets only Apple-signed programs ask, so this little library is loaded by /usr/bin/perl (np.pl).
#include <CoreFoundation/CoreFoundation.h>
#include <dispatch/dispatch.h>
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>

typedef void (*GetInfoFn)(dispatch_queue_t, void (^)(CFDictionaryRef));
typedef Boolean (*SendFn)(int, CFDictionaryRef);

static void *mr(void) { static void *h; if (!h) h = dlopen("/System/Library/PrivateFrameworks/MediaRemote.framework/MediaRemote", RTLD_NOW); return h; }

static void str(CFDictionaryRef d, const char *key) {
    CFStringRef k = CFStringCreateWithCString(NULL, key, kCFStringEncodingUTF8);
    CFTypeRef v = d ? CFDictionaryGetValue(d, k) : NULL; CFRelease(k);
    char buf[1024] = "";
    if (v && CFGetTypeID(v) == CFStringGetTypeID()) CFStringGetCString((CFStringRef)v, buf, sizeof buf, kCFStringEncodingUTF8);
    for (char *p = buf; *p; p++) if (*p == '\n' || *p == '\x1f') *p = ' ';
    printf("%s\x1f", buf);
}
static void num(CFDictionaryRef d, const char *key) {
    CFStringRef k = CFStringCreateWithCString(NULL, key, kCFStringEncodingUTF8);
    CFTypeRef v = d ? CFDictionaryGetValue(d, k) : NULL; CFRelease(k);
    double x = -1; if (v && CFGetTypeID(v) == CFNumberGetTypeID()) CFNumberGetValue((CFNumberRef)v, kCFNumberDoubleType, &x);
    printf("%g\x1f", x);
}
// title, artist, rate, elapsed, duration, then a newline
void jt_get(void *a, void *b) {
    GetInfoFn get = (GetInfoFn)dlsym(mr(), "MRMediaRemoteGetNowPlayingInfo"); if (!get) { printf("ERR\n"); return; }
    dispatch_semaphore_t s = dispatch_semaphore_create(0);
    get(dispatch_get_global_queue(0, 0), ^(CFDictionaryRef d) {
        if (!d || CFDictionaryGetCount(d) == 0) printf("NONE\n");
        else { str(d, "kMRMediaRemoteNowPlayingInfoTitle"); str(d, "kMRMediaRemoteNowPlayingInfoArtist"); num(d, "kMRMediaRemoteNowPlayingInfoPlaybackRate");
               num(d, "kMRMediaRemoteNowPlayingInfoElapsedTime"); num(d, "kMRMediaRemoteNowPlayingInfoDuration"); printf("\n"); }
        fflush(stdout); dispatch_semaphore_signal(s);
    });
    dispatch_semaphore_wait(s, dispatch_time(DISPATCH_TIME_NOW, 2 * NSEC_PER_SEC));
}
// JT_CMD: 2 toggle, 4 next, 5 previous
void jt_cmd(void *a, void *b) {
    SendFn send = (SendFn)dlsym(mr(), "MRMediaRemoteSendCommand"); const char *c = getenv("JT_CMD");
    if (send && c) send(atoi(c), NULL);
    usleep(400000);   // let the request leave before the process ends
    printf("OK\n"); fflush(stdout);
}
// the cover art of what plays, written to $JT_OUT
void jt_art(void *a, void *b) {
    GetInfoFn get = (GetInfoFn)dlsym(mr(), "MRMediaRemoteGetNowPlayingInfo"); const char *out = getenv("JT_OUT"); if (!get || !out) return;
    dispatch_semaphore_t s = dispatch_semaphore_create(0);
    get(dispatch_get_global_queue(0, 0), ^(CFDictionaryRef d) {
        CFTypeRef v = d ? CFDictionaryGetValue(d, CFSTR("kMRMediaRemoteNowPlayingInfoArtworkData")) : NULL;
        if (v && CFGetTypeID(v) == CFDataGetTypeID()) { FILE *f = fopen(out, "wb"); if (f) { fwrite(CFDataGetBytePtr((CFDataRef)v), 1, CFDataGetLength((CFDataRef)v), f); fclose(f); printf("OK\n"); } }
        else printf("NONE\n");
        fflush(stdout); dispatch_semaphore_signal(s);
    });
    dispatch_semaphore_wait(s, dispatch_time(DISPATCH_TIME_NOW, 2 * NSEC_PER_SEC));
}
