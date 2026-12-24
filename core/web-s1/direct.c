// Experimental S1 BIN demodulator. All offsets are original input frames.
// One instance per job, no imports, FIR, resampling or recording-sized storage.
#include <wasm_simd128.h>
#define EXPORT(name) __attribute__((export_name(#name)))
#define CAPACITY (19 + 65536 + 65535/120 + 3)
static short input[65536*2];
static unsigned char raw[CAPACITY];
static int offsets[CAPACITY];
static int polarity, edge, lastActive, leader, locked, ended;
static int count, start, units, bits, pulses, symbol, fault, where;
EXPORT(inputPtr) short *inputPtr(void) {return input;}
EXPORT(rawPtr) unsigned char *rawPtr(void) {return raw;}
EXPORT(offset) int offset(int index) {return offsets[index];}
EXPORT(errorAt) int errorAt(void) {return where;}

static void fail(int code,int frame) {
    if (!fault) { fault=code; where=frame; }
}
// S1 BIN has 19 header bytes, a check byte between 120-byte blocks
// and FF FF plus the final check byte. Kotlin still verifies all of these.
static int expected, complete, carrier, transients;
static void commit(void) {
    if (count>=CAPACITY) {fail(3,start);return;}
    offsets[count]=start;
    raw[count++]=bits;
    if (count==19 && raw[0]==0x67) {
        int minusOne=raw[16]*256+raw[17];
        expected=19+minusOne+1+minusOne/120+3;
    }
    bits=units=0;
}
static void bit(int value,int first) {
    // A shortened high-nibble stop carrier can end after 13..15 units.
    if (units>=13 && !value) commit();
    if (!units) start=first;
    if (units==0 || units==6) {
        if (value) fail(1,start);
    } else if (units==5 || units>=11) {
        if (!value) fail(1,start);
    } else bits|=value<<(units<5?units-1:units-3);
    ++units;
    if (units==13 && count+1==expected) {
        // The existing minimum stop length is sufficient for the final byte.
        commit();
        complete=1;
    } else if (units==16) commit();
}
static int firstPulse;
static void interval(int end,int rate) {
    if (complete) {
        // Allow up to 12 more 4 kHz bit periods (3 nominal stop bits
        // plus the extended carrier), then sparse switch-off transients.
        // Reject data pulses, sustained tones and a second recording.
        int width=end-edge;
        if (width>16) {
            if (++transients>8) fail(3,edge);
        } else if (transients || width*24000<rate*2 ||
                   width*16000>=rate*3 || ++carrier>192) fail(3,edge);
        return;
    }
    // 4 kHz and 2 kHz carriers: half periods of rate/8000 and rate/4000.
    if (end-edge>16) { if (locked) fail(1,edge); leader=0; return; }
    int ticks=(end-edge)*8000;
    int shortPulse=ticks*2<rate*3;
    if (ticks*3<rate*2 || ticks*3>rate*8) {
        if (locked) fail(1,edge);
        leader=0;
        return;
    }
    if (!locked) {
        if (shortPulse) { if (leader<1024) leader++; return; }
        if (leader<1024) {leader=0;return;}
        locked=1;
    }
    if (!pulses) { symbol=shortPulse; firstPulse=edge; }
    if (shortPulse!=symbol) {fail(1,edge);return;}
    if (++pulses==(symbol?16:8)) {
        bit(symbol,firstPulse);
        pulses=0;
    }
}
static void tail(int rate) {
    if (complete) { polarity=0; return; }
    if (locked) {
        // A final half cycle has no following opposite edge.
        interval(lastActive+1,rate);
        if (pulses || (units && units<13)) fail(2,units?start:edge);
        else if (units) commit();
        ended=!complete;
    }
    polarity=leader=locked=0;
}
static void accept(int pos,int sign,int rate) {
    if (polarity && pos-lastActive>16) tail(rate);
    if (complete && !polarity && ++transients>8) fail(3,pos);
    if (ended) { fail(3,pos);return; }
    if (sign!=polarity) {
        if (polarity) interval(pos,rate);
        edge=pos;
        polarity=sign;
    }
    lastActive=pos;
}
// A quiet bound on both channels suffices. A loud unused channel merely
// prevents the skip. Group the reductions to avoid a branch per vector.
static inline int quiet(const short *src,int samples) {
    v128_t peak=wasm_i16x8_splat(0);
    for (int j=0;j<samples;j+=64) {
        #pragma clang loop unroll(full)
        for (int k=0;k<64;k+=8)
            peak=wasm_u16x8_max(peak,wasm_i16x8_abs(wasm_v128_load(src+j+k)));
    }
    return !wasm_v128_any_true(wasm_u16x8_gt(peak,wasm_i16x8_splat(1023)));
}

// Extract just the high bytes. Retain the exact path for the dead band.
static inline v128_t high16(const short *src,int channels,int channel) {
    v128_t a=wasm_v128_load(src), b=wasm_v128_load(src+8);
    if (channels==1)
        return wasm_i8x16_shuffle(a,b,1,3,5,7,9,11,13,15,17,19,21,23,25,27,29,31);
    v128_t c=wasm_v128_load(src+16), d=wasm_v128_load(src+24);
    v128_t lo,hi;
    if (channel) {
        lo=wasm_i8x16_shuffle(a,b,3,7,11,15,19,23,27,31,0,0,0,0,0,0,0,0);
        hi=wasm_i8x16_shuffle(c,d,3,7,11,15,19,23,27,31,0,0,0,0,0,0,0,0);
    } else {
        lo=wasm_i8x16_shuffle(a,b,1,5,9,13,17,21,25,29,0,0,0,0,0,0,0,0);
        hi=wasm_i8x16_shuffle(c,d,1,5,9,13,17,21,25,29,0,0,0,0,0,0,0,0);
    }
    return wasm_i64x2_shuffle(lo,hi,0,2);
}

// One instance has a fixed rate. Cache both masks and the entering
// half-cycle state. Each 64-frame half contains at most one bit end:
// the shortest complete following bit requires 16*4 frames.
typedef unsigned long long Mask;
typedef struct {
    Mask a,b;
    unsigned short state;
    unsigned char last, partial, end[2];
} Pattern;
static Pattern patterns[8192];

static int learn(Pattern *p,Mask a,Mask b,unsigned state,int distance,int rate) {
    int shorts=0;
    // Normalize to a positive preceding sample. Only cache misses need
    // the actual transition masks. Do not mutate the entry until validated.
    Mask left=a^(a<<1),right=b^((b<<1)|(a>>63));
    if (!(left|right)) return 0;
    int prev=-distance,n=pulses,value=symbol;
    unsigned char ends[2]={0,0};
    for (int half=0;half<2;half++) {
        for (Mask m=half?right:left;m;m&=m-1) {
            int local=__builtin_ctzll(m),pos=64*half+local,dt=pos-prev;
            if (dt<4 || dt>(rate==44100?14:16) || (n && value!=(dt<=8))) return 0;
            if (!locked) {
                // Only a run of valid short half cycles can extend the leader.
                // A possible start bit goes back to the exact scalar path.
                if (dt>8) return 0;
                shorts++;
                prev=pos;
                continue;
            }
            value=dt<=8;
            if (++n==(value?16:8)) {
                ends[half]=1+local+64*value;
                n=0;
            }
            prev=pos;
        }
    }
    p->a=a; p->b=b; p->state=state;
    p->last=prev;
    p->partial=locked?((value<<4)|n):shorts;
    p->end[0]=ends[0]; p->end[1]=ends[1];
    return 1;
}

static inline Mask signs64(v128_t a,v128_t b,v128_t c,v128_t d) {
    return wasm_i8x16_bitmask(a)|((unsigned)wasm_i8x16_bitmask(b)<<16)
        |((Mask)wasm_i8x16_bitmask(c)<<32)|((Mask)wasm_i8x16_bitmask(d)<<48);
}

static inline v128_t margin(v128_t a,v128_t b) {
    v128_t bias=wasm_i8x16_splat(4);
    return wasm_u8x16_min(wasm_i8x16_add(a,bias),wasm_i8x16_add(b,bias));
}

static inline int strong128(const short *src,int channels,int channel,int at,int rate) {
    int distance=at-edge;
    if (distance>16) return 0;
    v128_t a=high16(src,channels,channel),b=high16(src+16*channels,channels,channel);
    v128_t c=high16(src+32*channels,channels,channel),d=high16(src+48*channels,channels,channel);
    v128_t e=high16(src+64*channels,channels,channel),f=high16(src+80*channels,channels,channel);
    v128_t g=high16(src+96*channels,channels,channel),h=high16(src+112*channels,channels,channel);
    v128_t lo=wasm_u8x16_min(margin(a,b),margin(c,d));
    v128_t hi=wasm_u8x16_min(margin(e,f),margin(g,h));
    if (wasm_v128_any_true(wasm_u8x16_lt(wasm_u8x16_min(lo,hi),wasm_i8x16_splat(8)))) return 0;
    Mask x=signs64(a,b,c,d),y=signs64(e,f,g,h);
    Mask invert=-(Mask)(polarity<0);
    Mask left=x^invert,right=y^invert;
    unsigned state=(locked<<10)|(distance<<5)|(pulses?(symbol<<4)|pulses:0);
    Mask mixed=left^(right*0x9e3779b97f4a7c15ULL);
    unsigned hash=(unsigned)mixed^(unsigned)(mixed>>32)^state;
    Pattern *p=&patterns[(hash*2654435761u)>>19];
    if ((p->a!=left || p->b!=right || p->state!=state) &&
        !learn(p,left,right,state,distance,rate)) return 0;
    if (!locked) {
        leader+=p->partial;
        if (leader>1024) leader=1024;
    } else {
        if (!pulses) firstPulse=edge;
        #pragma clang loop unroll(full)
        for (int i=0;i<2;i++) {
            if (p->end[i]) {
                int code=p->end[i]-1;
                bit(code>>6,firstPulse);
                if (fault) return 1;
                firstPulse=at+64*i+(code&63);
            }
        }
        pulses=p->partial&15;
        symbol=p->partial>>4;
    }
    edge=at+p->last;
    polarity=(y>>63)?-1:1;
    lastActive=at+127;
    return 1;
}

// Hysteretic zero crossing. Ignore the dead band and jump directly to
// opposite-polarity samples. An eight-frame vector cannot span a 16-frame gap.
EXPORT(push) int push(int rate,int channels,int channel,int first,int n) {
    int i=0,nextProbe=0;
    for (;i+8<=n && !fault;i+=8) {
        if (i>=nextProbe && i+1024<=n) {
            nextProbe=i+1024;
            if (quiet(input+i*channels,1024*channels)) {
                if (polarity) tail(rate);
                i+=1024-8;
                continue;
            }
        }
        while (i+128<=n && !fault && !complete && count+1!=expected && polarity && first+i-lastActive<=16 &&
               strong128(input+i*channels,channels,channel,first+i,rate))
            i+=128;
        if (fault || i+8>n) break;
        // If a tone ends in the middle of a slice, the next iteration can
        // resume quiet skipping. Retain the exact transition near the seam.
        v128_t a=wasm_v128_load(input+i*channels);
        if (channels==2) {
            v128_t b=wasm_v128_load(input+i*2+8);
            a=channel ? wasm_i16x8_shuffle(a,b,1,3,5,7,9,11,13,15)
                      : wasm_i16x8_shuffle(a,b,0,2,4,6,8,10,12,14);
        }
        unsigned hi=wasm_i16x8_bitmask(wasm_i16x8_gt(a,wasm_i16x8_splat(1023)));
        unsigned lo=wasm_i16x8_bitmask(wasm_i16x8_lt(a,wasm_i16x8_splat(-1023)));
        unsigned active=hi|lo;
        if (!active) continue;
        int at=first+i;
        unsigned mask=1u<<__builtin_ctz(active);
        if (!polarity || at+__builtin_ctz(active)-lastActive>16)
            accept(at+__builtin_ctz(active),(hi&mask)?1:-1,rate);
        unsigned remaining=active;
        while (!fault) {
            unsigned opposite=remaining&(polarity>0?lo:hi);
            if (!opposite) break;
            int j=__builtin_ctz(opposite);
            // Inside this vector all gaps are shorter than the tail threshold.
            lastActive=at+j;
            accept(at+j,polarity>0?-1:1,rate);
            remaining&=~((2u<<j)-1);
        }
        lastActive=at+31-__builtin_clz(active);
    }
    for (;i<n && !fault;i++) {
        int v=input[i*channels+channel];
        if (v>=1024 || v<=-1024) accept(first+i,v>0?1:-1,rate);
    }
    if (!fault && polarity && first+n-1-lastActive>16) tail(rate);
    return fault;
}
EXPORT(finishDirect) int finishDirect(int rate) {
    if (polarity && !fault) tail(rate);
    return fault?-fault:count;
}
