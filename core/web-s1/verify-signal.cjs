// Run after package.cjs. Compare the same release with and without WebAssembly.
const assert = require('node:assert/strict')
const fs = require('node:fs')
const vm = require('node:vm')
const wasm = new WebAssembly.Module(fs.readFileSync('build/signal.wasm'))
assert.deepEqual(WebAssembly.Module.imports(wasm), [])
const fast = require('./build/sharp/sharp-s1.js')
const context = vm.createContext({WebAssembly:undefined, atob, Int8Array})
for (const file of ['kotlin-kotlin-stdlib.js','sharp-s1.js'])
  vm.runInContext(fs.readFileSync('build/sharp/'+file,'utf8'), context)
const slow = context['sharp-s1']
const model = 'pc-1360k'
const payload = Int8Array.from({length:121}, (_,i)=>i*77+1)
const signal = fast.encodeBin(model,'ROM',0,payload).subarray(44)

// Exercise phase wrap, endpoint extension and exact half-sample rounding with
// known coefficients so this check is independent of the demodulator.
function checkFir(rate, channels, ch) {
  const api = new WebAssembly.Instance(wasm).exports
  const memory = api.memory.buffer
  const input = new Int16Array(memory, api.pcmPtr(), 131072)
  const output = new Int16Array(memory, api.outPtr(), 24576)
  const phases = rate===48000 ? 1 : 160
  const kernel = new Float64Array(memory, api.kernelPtr(), phases*65)
  for(let p=0;p<phases;p++) {
    kernel[p*65]=0.25
    kernel[p*65+1+p%63]=0.5
    kernel[p*65+64]=0.25
  }
  api.configure(phases)
  const src = []
  let done=0
  function compare(n) {
    for(let i=0;i<n;i++,done++) {
      const pos=Math.floor(done*rate/16000)
      const at=j=>src[Math.min(src.length-1,Math.max(0,pos+j-32))]
      const expected=Math.round((at(0)+2*at(1+done%phases%63)+at(64))/4)
      assert.equal(output[i],expected||0)
    }
  }
  for(const n of [1,31,32,33,254,65536,1,65536,8191,65536,17]) {
    for(let i=0;i<n*channels;i++) input[i]=n===8191?0:Math.imul(i+7,17317)
    for(let i=0;i<n;i++) src.push(ch<0?Math.trunc((input[2*i]+input[2*i+1])/2):input[i*channels+ch])
    compare(api.convert(rate,n,channels,ch))
  }
  compare(api.finishPcm(rate,src.length))
  assert.equal(done,Math.floor(src.length*16000/rate))
}

for(const rate of [44100,48000]) {
  for(const [channels,ch] of [[1,0],[2,0],[2,1],[2,-1]]) checkFir(rate,channels,ch)
  const lead=70031, n=lead+Math.floor(signal.length*rate/8000)+4096
  const bytes=new Int8Array(n*4)
  let seed=42
  for(let i=0;i<n;i++){
    const x=i<lead||i>=n-4096?0:((signal[Math.floor((i-lead)*8000/rate)]&255)-128)*256
    seed=(Math.imul(seed,1664525)+1013904223)>>>0
    const v=Math.min(32767,Math.max(-32768,x+(seed>>>24)-128))
    bytes[i*4+2]=v
    bytes[i*4+3]=v>>8
  }
  for(const trim of [0,4096,6096]){
    function run(engine,step) {
      const d=new engine.BinStream(model,rate,2,16,n-trim,1)
      assert.equal(d.accelerated,engine===fast)
      for(let i=0;i<n-trim;i+=step)d.feed(bytes.subarray(4*i,4*Math.min(i+step,n-trim)),i)
      try { return Array.from(d.finish().bytes) }
      catch(e) { return {message:e.message,frame:d.errorFrame} }
    }
    const reference=run(slow,65536)
    if(!trim)assert.deepEqual(reference,Array.from(payload))
    else assert(reference.frame>0 && reference.message.includes('TRUNCATED_INPUT'))
    for(const step of [1,8159,65536,n])assert.deepEqual(run(fast,step),reference)
  }
}
console.log('Wasm FIR samples, stereo selection, BIN bytes and error positions matched')

// Cross a long pure digital zero region, including calls smaller than the FIR
// window, then change a single sample. No segment may reset the filter.
for (const rate of [44100,48000]) {
  const api = new WebAssembly.Instance(wasm).exports
  const input = new Int16Array(api.memory.buffer,api.pcmPtr(),131072)
  const out = new Int16Array(api.memory.buffer,api.outPtr(),24576)
  const weights = new Float64Array(api.memory.buffer,api.kernelPtr(),160*65)
  for (let i=0;i<160;i++) weights[65*i+32]=1
  const samples=[]
  let done=0
  function check(n) {
    for (let i=0;i<n;i++,done++) assert.equal(out[i],samples[Math.floor(done*rate/16000)])
  }
  for(const n of [256,257,65536,65535,17,1,260,511,32,65536,65536,513,1]) {
    input.fill(0)
    if(n===1)input[1]=-32768
    if(n===511)input[1021]=32123
    for(let i=0;i<n;i++)samples.push(input[2*i+1])
    check(api.convert(rate,n,2,1))
  }
  check(api.finishPcm(rate,samples.length))
  assert.equal(done,Math.floor(samples.length*16000/rate))
}
console.log('Silence boundaries and isolated samples matched')

// Force every phase through the fixed-point path and compare every result to
// the original 65-tap sum, including clipped signals and near-half values.
for (const rate of [44100,48000]) {
  const api = new WebAssembly.Instance(wasm).exports
  const memory = api.memory.buffer
  const input = new Int16Array(memory,api.pcmPtr(),131072)
  const out = new Int16Array(memory,api.outPtr(),24576)
  const phases = rate===48000?1:160
  const weights = new Float64Array(memory,api.kernelPtr(),65*phases)
  for(let p=0;p<phases;p++) {
    let sum=0
    for(let j=0;j<65;j++){
      const d=j-32-((p*rate)%16000)/16000
      const x=Math.PI*13000/rate*d
      const w=(x?Math.sin(x)/x:1)*(Math.abs(d)>32?0:0.5+0.5*Math.cos(Math.PI*d/32))
      sum+=weights[65*p+j]=w
    }
    for(let j=0;j<65;j++)weights[65*p+j]/=sum
  }
  api.configure(phases)
  let seed=45,done=0
  const src=[]
  function compare(n,quiet) {
    for(let i=0;i<n;i++,done++) {
      const center=Math.floor(done*rate/16000), start=(done%phases)*65
      let value=0
      for(let j=0;j<65;j++)
        value+=src[Math.max(0,Math.min(src.length-1,center+j-32))]*weights[start+j]
      const reference=Math.max(-32768,Math.min(32767,Math.round(value)))||0
      if(quiet && i<n-12) {
        assert(Math.abs(reference)<1024)
        assert.equal(out[i],0)
      } else assert.equal(out[i],reference)
    }
  }
  for(const [count,mode] of [[65536,0],[65536,1],[60111,2],[65536,3],[65536,3],[65536,4],[65536,5]]){
    for(let i=0;i<count;i++) {
      seed=(Math.imul(seed,1664525)+1013904223)>>>0
      const noise=(seed>>>24)-128
      const v=mode===0?(seed>>16):mode===1?((i%8<4?31000:-31000)+noise):
        mode===2?(i&1?32767:-32768):mode===4 && i===32123?-32768:noise
      src.push(input[i]=v)
    }
    const searching=mode>=3 && mode!==5
    const n=api.convert(rate,count,1,0,+searching)
    if(mode===4 || !searching) assert.equal(api.isSilent(),0)
    compare(n,api.isSilent())
  }
  compare(api.finishPcm(rate,src.length),false)
  assert.equal(done,Math.floor(src.length*16000/rate))
}
console.log('Noisy FIR, full-scale, active decoding and quiet history matched')

// Locked windows: test reuse, rejection of an isolated outlier, loss of sync,
// end-of-file near a frame boundary and splitting across a pending frame.
for (const rate of [44100,48000]) {
  const n=Math.floor(signal.length*rate/8000)+5000
  for (const amplitude of [128,257,1800]) {
    const pcm=new Int8Array(n*2)
    let seed=123
    for(let i=0;i<n;i++) {
      seed=(Math.imul(seed,1664525)+1013904223)>>>0
      const sample=((signal[Math.floor(i*8000/rate)]??-128)&255)-128
      const value=Math.min(32767,Math.max(-32768,sample*256+Math.floor((seed/2147483648-1)*amplitude)))
      pcm[i*2]=value
      pcm[i*2+1]=value>>8
    }
    for (const change of ['original','spike','gap','cut']) {
      const data=pcm.slice()
      const mid=Math.floor(n*0.8)
      if(change==='spike')data[mid*2+1]^=127
      if(change==='gap')data.fill(0,mid*2,mid*2+4000)
      const length=change==='cut'?n-7200:n
      function decode(lib,step) {
        const stream=new lib.BinStream(model,rate,1,16,length,0)
        for(let i=0;i<length;i+=step)
          stream.feed(data.subarray(i*2,Math.min(length,i+step)*2),i)
        try {return Array.from(stream.finish().bytes)}
        catch(e){return [e.message,stream.errorFrame]}
      }
      const ref=decode(slow,8191)
      if(change==='original')assert.deepEqual(ref,Array.from(payload))
      if(change==='cut'||change==='gap')assert.equal(typeof ref[0],'string')
      for(const step of [16384,65535,65536,262144,n])
        assert.deepEqual(decode(fast,step),ref,rate+' '+amplitude+' '+change+' '+step)
    }
  }
}
console.log('Locked noisy frames, outliers, gaps and truncation matched')
