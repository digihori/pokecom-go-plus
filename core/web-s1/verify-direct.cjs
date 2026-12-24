// Exercise the actual UMD entry, including test-only dispatch.
const fs=require('node:fs'), vm=require('node:vm'), assert=require('node:assert/strict')
const ctx=vm.createContext({atob,Int8Array,TextDecoder,TextEncoder})
const dir='build/sharp-direct/'
for (const f of require('./'+dir+'manifest.json').files)
  vm.runInContext(fs.readFileSync(dir+f.path,'utf8'),ctx)
const engine=ctx.SharpConverter
const data=Int8Array.from({length:121},(_,i)=>73*i+128)
const model='pc-1360k'
const wav=engine.encodeBin(model,'ROM',0,data)
const src=wav.subarray(44)
for(const rate of [44100,48000]){
  for(const lead of [0,1,137,65535]) {
    const n=lead+Math.floor(src.length*rate/8000)+4096
    const pcm=new Int8Array(4*n)
    let seed=42
    for(let i=0;i<n;i++) {
      const source=src[Math.floor((i-lead)*8000/rate)]
      seed=(Math.imul(seed,1664525)+1013904223)>>>0
      const value=(source===undefined?0:((source&255)-128)*(lead===1?-120:120))+(seed>>>24)-128
      pcm[4*i+2]=value
      pcm[4*i+3]=value>>8
    }
    function decode(bytes,step){
      const stream=new engine.BinStream(model,rate,2,16,bytes.length/4,1)
      assert.equal(stream.direct,true)
      for(let i=0;i<bytes.length;i+=4*step)
        stream.feed(bytes.subarray(i,i+4*step),i/4)
      try {
        const result=stream.finish()
        assert.equal(result.name,'ROM')
        assert.equal(result.startAddress,0)
        assert.equal(result.endAddress,120)
        assert.deepEqual(Array.from(result.bytes),Array.from(data))
        return null
      } catch(e) {
        if(e.code==='ERR_ASSERTION')throw e
        return [e.message,stream.errorFrame]
      }
    }
    if (lead===0) {
      // Real PC-1401 stops mid-carrier. PC-1360K continues for eight bits.
      const end=n-4096
      const stop=pcm.slice(),extended=pcm.slice()
      const stopped=new Int16Array(stop.buffer),extra=new Int16Array(extended.buffer)
      for(let i=end-8;i<end+500;i++) stopped[2*i+1]=stopped[2*(end-8)+1]
      for(let i=end;i<Math.ceil((src.length+128)*rate/8000);i++)
        extra[2*i+1]=Math.floor(i*8000/rate)%2?-15000:15000
      const twice=new Int8Array(pcm.length*2)
      twice.set(pcm);twice.set(pcm,pcm.length)
      for(const step of [1,127,65536]){
        assert.equal(decode(stop,step),null)
        assert.equal(decode(extended,step),null)
        assert.match(decode(twice,step)[0],/TRAILING_DATA/)
      }
      const start=src.findIndex((v,i)=>i>0 && v===src[i-1])-1
      assert(start>1025)
      for (const cycles of [1023,1024,1025]) {
        const trimmed=pcm.subarray(4*Math.ceil((start-cycles)*rate/8000))
        const ref=decode(trimmed,1)
        assert.equal(ref===null,cycles>=1024)
        for (const step of [127,128,129,65536]) assert.deepEqual(decode(trimmed,step),ref)
      }
    }
    const cut=pcm.subarray(0,(n-6000)*4)
    const gap=pcm.slice()
    gap.fill(0,Math.floor(n*0.8)*4,Math.floor(n*0.8)*4+4096)
    for(const trial of [pcm,cut,gap]){
      const ref=decode(trial,n)
      if(trial===pcm) assert.equal(ref,null)
      else assert(ref && ref[1]>=lead)
      for(const step of [1,7,8191,65535,65536,262144])
        assert.deepEqual(decode(trial,step),ref)
    }
  }
  console.log(rate,'direct: offsets, polarity, splits, gap and truncation passed')
}

// Single-frame calls exercise only the scalar path. Compare to batched
// scanning across quiet probes, sign-mask boundaries and dead-band values.
for (const rate of [44100,48000]) {
  const lead=1024*3+31, n=lead+Math.floor(src.length*rate/8000)+4096
  for (const [channels,ch] of [[1,0],[2,0],[2,1]]) {
    for (const level of [1024,1025,12000,32767]) {
      const stride=channels*2
      const pcm=new Int8Array(n*stride)
      const view=new DataView(pcm.buffer)
      for(let i=0;i<n;i++) {
        const x=src[Math.floor((i-lead)*8000/rate)]
        let v=x===undefined ? (i&1?1023:-1023) : (x&128?level:-level)
        // Sweep the strong high bytes and vary the unused channel independently.
        if(x!==undefined && level===32767) {
          const magnitude=1024+((i*259)%31744)
          v=x&128 ? magnitude : -magnitude-1
        }
        if(x!==undefined && level===12000 && i%19===0) v=0
        view.setInt16(i*stride+ch*2,v,true)
        if(channels===2 && ch===0)view.setInt16(i*stride+2,-32768,true)
        if(channels===2 && level===32767)view.setInt16(i*stride+(1-ch)*2,i*7919,true)
      }
      function run(step) {
        const d=new engine.BinStream(model,rate,channels,16,n,ch)
        for(let i=0;i<n;i+=step)d.feed(pcm.subarray(i*stride,(i+step)*stride),i)
        try {return Array.from(d.finish().bytes)}
        catch(e){return [e.message,d.errorFrame]}
      }
      const scalar=run(1)
      if(level!==12000)assert.deepEqual(scalar,Array.from(data))
      for(const step of [31,32,33,63,64,65,127,128,129,1023,1024,1025,65536,n])assert.deepEqual(run(step),scalar)
    }
  }
}
console.log('Direct SIMD thresholds, quiet spans and channel selection matched scalar')

// Stretch each half-cycle independently to the inclusive timing limits.
// Move one edge beyond a limit and compare the exact failure position too.
for (const rate of [44100,48000]) {
  const high=rate===44100?14:16
  for (const bad of [0,3,high+1]) {
    const samples=[]
    let k=0
    for(let i=0;i<src.length;) {
      let j=i+1
      while(j<src.length && !((src[j]^src[i])&128))j++
      const len=j-i===1 ? (k%3?4:8) : (k%3?9:high)
      const n=bad && i>=src.length/2 && i< src.length/2+2 ? bad : len
      for(let t=0;t<n;t++)samples.push(src[i]&128?14000:-14000)
      i=j
      k++
    }
    const pcm=new Int8Array(Int16Array.from(samples).buffer)
    function decode(step) {
      const d=new engine.BinStream(model,rate,1,16,samples.length,0)
      for(let i=0;i<samples.length;i+=step)d.feed(pcm.subarray(i*2,(i+step)*2),i)
      try {return Array.from(d.finish().bytes)}
      catch(e){return [e.message,d.errorFrame]}
    }
    const ref=decode(1)
    if(!bad)assert.deepEqual(ref,Array.from(data))
    else assert.equal(typeof ref[0],'string')
    for(const step of [32,64,65,97,127,128,129,65536])assert.deepEqual(decode(step),ref)
  }
}
