// Optional wasm32 loops for S1BinaryStream. No imports, allocation or file access.
// One instance per transfer. Kotlin owns the kernels, protocol and error positions.
#include <wasm_simd128.h>
typedef short sample;
typedef unsigned int u32;
#define EXPORT(name) __attribute__((export_name(#name)))
static sample pcm[65536*2], input[65536+256], workspace[8192+24576], scan[8192];
static sample *const output=workspace+8192;
static int prefix=-1, margin;
static int checkedFrame(const sample *p,int error);
// Called immediately before convert, using the unconsumed, locked PCM prefix.
EXPORT(pending) void pending(int n) {
    if (n>=0 && n<=8192) {
        __builtin_memcpy(output-n,scan,2*n);
        prefix=n;
    }
}
static double weights[160][65];
static int used=32, phase, produced, started, silent;
static struct {
    sample window[254], values[64];
    int phaseKey;
    u32 hash;
} entries[128][4];
static unsigned char replace[128];

EXPORT(pcmPtr) sample *pcmPtr(void) { return pcm; }
EXPORT(outPtr) sample *outPtr(void) { return output; }
EXPORT(scanPtr) sample *scanPtr(void) { return scan; }
EXPORT(kernelPtr) double *kernelPtr(void) { return weights[0]; }
EXPORT(isSilent) int isSilent(void) { return silent; }

static sample convolve(const sample *src, int kernel) {
    double value=0;
    for (int j=0;j<65;j++) value+=src[j]*weights[kernel][j];
    if (value>=32767) return 32767;
    if (value<=-32768) return -32768;
    // Kotlin roundToInt resolves ties toward positive infinity.
    int whole=(int)value;
    double part=value-whole;
    return whole+(part>=0.5)-(part < -0.5);
}

// Two signed dot products give a fixed-point estimate of the first 64 taps.
// The last tap is evaluated in double. Only accept an estimate whose entire
// error interval rounds to the same PCM sample.
static struct kernel {
    sample hi[64], lo[64];
    double bound;
} fixed[160];
static int quietLimit;
EXPORT(configure) void configure(int count) {
    double largest=0;
    for (int k=0;k<count;k++) {
        struct kernel *f=fixed+k;
        int absHi=0;
        double residual=0, norm=0;
        for (int j=0;j<64;j++) {
            double w=weights[k][j];
            int hi=(int)__builtin_nearbyint(w*16384);
            int lo=(int)__builtin_nearbyint((w*16384-hi)*4096);
            f->hi[j]=hi;
            f->lo[j]=lo;
            absHi+=__builtin_abs(hi);
            residual+=__builtin_fabs(w-(hi*4096+lo)/67108864.0);
            norm+=__builtin_fabs(w);
        }
        norm+=__builtin_fabs(weights[k][64]);
        if (norm>largest) largest=norm;
        // Each low lane sums 16 products of at most 2048 * 32768. Reduce
        // lanes in double. The high coefficient sum bounds all products for
        // input. 1e-6 also covers binary64 summation error for norm <= 4.
        f->bound=absHi<=65535 && norm<=4 ?
            32768*residual+0.000001 : 1;
    }
    // A 256-count input perturbation changes each rounded, clipped output
    // by at most ceil(256 * max kernel L1 norm), plus one for FP rounding.
    margin=largest>0 && largest<=4 ? (int)__builtin_ceil(256*largest)+1 : 0;
    quietLimit=largest>0 && largest<=4 ? (int)(1022/largest) : 0;
}

static double sum4(v128_t x) {
    return (double)wasm_i32x4_extract_lane(x,0)+wasm_i32x4_extract_lane(x,1)+
           wasm_i32x4_extract_lane(x,2)+wasm_i32x4_extract_lane(x,3);
}

static sample filtered(const sample *src,int k) {
    const struct kernel *f=fixed+k;
    if (f->bound<=0 || f->bound>=0.5) return convolve(src,k);
    v128_t a=wasm_i32x4_splat(0), b=a;
    #pragma clang loop unroll(full)
    for (int i=0;i<64;i+=8) {
        v128_t x=wasm_v128_load(src+i);
        a=wasm_i32x4_add(a,wasm_i32x4_dot_i16x8(x,wasm_v128_load(f->hi+i)));
        b=wasm_i32x4_add(b,wasm_i32x4_dot_i16x8(x,wasm_v128_load(f->lo+i)));
    }
    double approx=sum4(a)/16384.0+sum4(b)/67108864.0+src[64]*weights[k][64];
    double nearest=__builtin_nearbyint(approx);
    if (__builtin_fabs(approx-nearest)+f->bound>=0.5) return convolve(src,k);
    return nearest>=32767 ? 32767 : nearest<=-32768 ? -32768 : (sample)nearest;
}

static void block(int rate, int pos, int dest, int tolerance) {
    int length=(phase+63*rate)/16000+65;
    sample *src=input+pos;
    u32 hash=phase;
    for (int j=0;j<length;j+=5) hash=(hash^(u32)(src[j]<0))*16777619u;
    int set=(hash^(hash>>16))&127;
    for (int way=0;way<4;way++) {
        __typeof__(entries[0][0]) *e=&entries[set][way];
        if (e->phaseKey!=phase+1 || e->hash!=hash) continue;
        // Always compare to an exactly filtered window. Never cache an estimate.
        int j=0;
        v128_t peak=wasm_i16x8_splat(0);
        for (;j+8<=length;j+=8) {
            v128_t a=wasm_v128_load(src+j), b=wasm_v128_load(e->window+j);
            peak=wasm_u16x8_max(peak,wasm_i16x8_abs(wasm_i16x8_sub_sat(a,b)));
        }
        if (wasm_v128_any_true(wasm_u16x8_gt(peak,wasm_i16x8_splat(tolerance)))) continue;
        while (j<length && __builtin_abs(src[j]-e->window[j])<=tolerance) j++;
        if (j==length) {
            __builtin_memcpy(output+dest,e->values,128);
            return;
        }
    }
    __typeof__(entries[0][0]) *e=&entries[set][replace[set]++&3];
    e->hash=hash;
    e->phaseKey=phase+1;
    __builtin_memcpy(e->window,src,2*length);
    for (int j=0;j<64;j++) {
        int offset=(phase+j*rate)/16000;
        int kernel=rate==48000?0:(produced+dest+j)%160;
        output[dest+j]=e->values[j]=filtered(src+offset,kernel);
    }
}

// 16-bit PCM. Keep less than 254 pending samples across calls, including left history.
EXPORT(convert) int convert(int rate,int frames,int channels,int channel,int searching) {
    int pendingCount=prefix;
    prefix=-1;
    int end=used+frames;
    // Extract eight stereo frames per pair of loads. Include retained FIR history
    // when deciding whether every output in this call is exactly zero.
    int any=0,j=0;
    for (int k=0;k<used;k++) any|=input[k];
    // An all-zero PCM slice after a quiet history needs no deinterleaving.
    // Use a vector reduction and preserve the final overlap and fractional phase.
    if (!any && frames>=256) {
        v128_t bits=wasm_i32x4_splat(0);
        int k=0;
        for (;k+8<=frames*channels;k+=8)
            bits=wasm_v128_or(bits,wasm_v128_load(pcm+k));
        int nonzero=wasm_v128_any_true(bits);
        for (;k<frames*channels;k++) nonzero|=pcm[k];
        if (!nonzero) {
            int blocks=1+((end-253)*16000-1-phase)/(64*rate);
            int n=blocks*64;
            phase+=n*rate;
            used=end-phase/16000;
            phase%=16000;
            produced+=n;
            started=silent=1;
            __builtin_memset(input,0,used*2);
            __builtin_memset(output,0,n*2);
            return n;
        }
    }
    if (channels==2 && channel>=0) {
        v128_t acc=wasm_i32x4_splat(0);
        for (;j+8<=frames;j+=8) {
            v128_t a=wasm_v128_load(pcm+2*j), b=wasm_v128_load(pcm+2*j+8);
            v128_t v=channel ? wasm_i16x8_shuffle(a,b,1,3,5,7,9,11,13,15)
                             : wasm_i16x8_shuffle(a,b,0,2,4,6,8,10,12,14);
            wasm_v128_store(input+used+j,v);
            acc=wasm_v128_or(acc,v);
        }
        any|=wasm_v128_any_true(acc);
    }
    for (;j<frames;j++) {
        int v=channels==2 && channel<0 ? (pcm[2*j]+pcm[2*j+1])/2 :
                    pcm[j*channels+(channel>0)];
        input[used+j]=v;
        any|=v;
    }
    if (!started) {
        for (int k=0;k<32;k++) input[k]=input[32];
        started=1;
    }
    // Only while searching with no pending leader. Test the complete FIR
    // support including history. Preserve the last 12 outputs needed by the
    // next eight-sample difference window with a four-sample lag.
    if (any && searching && quietLimit>0 && end>=254) {
        int k=0;
        v128_t peak=wasm_i16x8_splat(0);
        for (;k+8<=end;k+=8)
            peak=wasm_u16x8_max(peak,wasm_i16x8_abs(wasm_v128_load(input+k)));
        int loud=wasm_v128_any_true(wasm_u16x8_gt(peak,wasm_i16x8_splat(quietLimit)));
        for (;k<end;k++) loud|=__builtin_abs(input[k])>quietLimit;
        if (!loud) {
            int n=64*(1+((end-253)*16000-1-phase)/(64*rate));
            __builtin_memset(output,0,2*(n-12));
            for (int i=n-12;i<n;i++)
                output[i]=convolve(input+(phase+i*rate)/16000,rate==48000?0:(produced+i)%160);
            phase+=n*rate;
            int pos=phase/16000;
            phase%=16000;
            used=end-pos;
            __builtin_memmove(input,input+pos,2*used);
            produced+=n;
            silent=1;
            return n;
        }
    }
    silent=!any;
    int pos=0,n=0;
    int initialPhase=phase;
    int limit=0;
    if (any && margin && pendingCount>=0 && end>=254) {
        int count=64*(1+((end-253)*16000-1-phase)/(64*rate));
        if (count>=2048) limit=count-1088;
    }
    while (pos+254<=end) {
        if (any) block(rate,pos,n,n<limit?256:0);
        phase+=64*rate;
        pos+=phase/16000;
        phase%=16000;
        n+=64;
    }
    // Prove every affected decision up to the exact suffix, including the
    // pending prefix. On uncertainty restore the whole tentative region before
    // exposing it to Kotlin. No decoder state has been committed yet.
    for (int i=-pendingCount;limit && i<limit+12;i+=512) {
        if (checkedFrame(output+i,margin)>=0) continue;
        for (int j=0;j<limit;j++) {
            int offset=(initialPhase+j*rate)/16000;
            output[j]=filtered(input+offset,rate==48000?0:(produced+j)%160);
        }
        break;
    }
    if (!any) __builtin_memset(output,0,n*2);
    used=end-pos;
    __builtin_memmove(input,input+pos,2*used);
    produced+=n;
    return n;
}

EXPORT(finishPcm) int finishPcm(int rate,int total) {
    int n=(int)((long long)total*16000/rate)-produced;
    for (int j=used;j<used+32;j++) input[j]=input[used-1];
    silent=0;
    for (int j=0;j<n;j++) {
        int offset=(phase+j*rate)/16000;
        output[j]=convolve(input+offset,rate==48000?0:(produced+j)%160);
    }
    return n;
}

// Fast path only for a full 16-unit frame whose next edge is exactly on time.
// Other alignments and all failures are delegated to S1SignalDecoder.
static int symbol(const sample *p,int error) {
    v128_t a=wasm_v128_load(p+4), b=wasm_v128_load(p+12), c=wasm_v128_load(p+20);
    v128_t low=wasm_i16x8_min(a,wasm_i16x8_min(b,c));
    v128_t high=wasm_i16x8_max(a,wasm_i16x8_max(b,c));
    int lo=32767,hi=-32768;
    for (int j=0;j<8;j++) {
        int x=((__i16x8)low)[j], y=((__i16x8)high)[j];
        if (x<lo) lo=x;
        if (y>hi) hi=y;
    }
    if (hi-lo<4096+2*error) return -1;
    v128_t mid=wasm_i16x8_splat((hi+lo)/2);
    // Sample and midpoint can each move by error. Require all comparisons
    // stable, including integer center truncation toward zero.
    if (error) {
        v128_t near=wasm_i16x8_abs(wasm_i16x8_sub_sat(a,mid));
        near=wasm_u16x8_min(near,wasm_i16x8_abs(wasm_i16x8_sub_sat(b,mid)));
        near=wasm_u16x8_min(near,wasm_i16x8_abs(wasm_i16x8_sub_sat(c,mid)));
        if (wasm_v128_any_true(wasm_u16x8_le(near,wasm_i16x8_splat(2*error+1)))) return -1;
    }
    u32 bits=wasm_i16x8_bitmask(wasm_i16x8_gt(a,mid)) |
            (wasm_i16x8_bitmask(wasm_i16x8_gt(b,mid))<<8) |
            (wasm_i16x8_bitmask(wasm_i16x8_gt(c,mid))<<16);
    int crossings=__builtin_popcount((bits^(bits>>1))&0x7fffff);
    // crossings * 16000 / 23 within [6000,10000] or [2500,5500].
    if (crossings>=9 && crossings<=14) return 1;
    return crossings>=4 && crossings<=7?0:-1;
}
static int delta(const sample *p) { return __builtin_abs(p[0]-p[-4]); }
static int difference(const sample *p) {
    int sum=0;
    for (int j=-7;j<=0;j++) sum+=delta(p+j);
    return sum/8;
}
static int checkedFrame(const sample *p,int error) {
    for (int u=13;u<16;u++) {
        const sample *q=p+u*32-6;
        int sum=0;
        for (int i=-8;i<0;i++) sum+=delta(q+i);
        for (int j=0;j<=16;j++) {
            int prev=sum;
            sum+=delta(q+j)-delta(q+j-8);
            if (prev/8<=5120+2*error && sum/8>5120-2*error) return -1;
        }
    }
    const sample *next=p+512;
    if (difference(next+2)<=5120+2*error || difference(next+1)>5120-2*error ||
        symbol(next,error)!=0 || symbol(next+160,error)!=1 || symbol(next+192,error)!=0 || symbol(next+352,error)!=1) return -1;
    int value=0;
    for (int i=0;i<16;i++) {
        int bit=symbol(p+i*32,error);
        if (bit<0) return -1;
        if (i==0 || i==6) { if (bit) return -1; }
        else if (i==5 || i>=11) { if (!bit) return -1; }
        else value|=bit<<(i<5?i-1:i-3);
    }
    return value;
}

EXPORT(regular) int regular(int start) { return checkedFrame(scan+start,0); }
