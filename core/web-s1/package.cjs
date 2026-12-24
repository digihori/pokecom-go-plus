// Assemble a local Worker dependency. Test the browser globals without CommonJS.
const fs = require('node:fs')
const vm = require('node:vm')
const assert = require('node:assert/strict')
const crypto = require('node:crypto')
const git = (...args) => require('node:child_process').execFileSync('git', args, {encoding:'utf8'}).trim()
const direct = process.env.S1_DIRECT === '1'
const directory = direct ? 'build/sharp-direct/' : 'build/sharp/'
const source = 'build/engine/js/packages/sharp-s1/kotlin/'
const hash = bytes => crypto.createHash('sha256').update(bytes).digest('hex')
const context = vm.createContext({TextEncoder, TextDecoder, Int8Array, Uint8Array})
const files = []
fs.mkdirSync(directory, {recursive:true})
function add(path, content) {
  fs.writeFileSync(directory + path, content)
  const bytes = fs.readFileSync(directory + path)
  files.push({path, sha256:hash(bytes)})
  vm.runInContext(bytes.toString(), context, {filename:path})
}
for (const path of ['kotlin-kotlin-stdlib.js', 'sharp-s1.js']) {
  let js = fs.readFileSync(source + path, 'utf8').replace(/^\/\/# sourceMappingURL=.*$/gm, '')
  if (path === 'sharp-s1.js') {
    if (direct) {
      assert.equal(js.split('__DIRECT_WASM__').length,2)
      js=js.replace('__DIRECT_WASM__',fs.readFileSync('build/direct.wasm').toString('base64'))
    }
    assert.equal(js.split('__SHARP_SIGNAL_WASM__').length, 2)
    js = js.replace('__SHARP_SIGNAL_WASM__', fs.readFileSync('build/signal.wasm').toString('base64'))
  }
  add(path, js)
}
const engine = context['sharp-s1']
const version = {api:'0.1', vendor:'sharp', version:direct?'s3-bin-1':'s3-bin-1-portable', sourceCommit:git('rev-parse','HEAD'),
  dirty:Boolean(git('status','--porcelain'))}
const capabilities = []
const pcm = {sampleRates:[8000], bits:[8], channels:[1]}
const both = ['encode','decode']
for (const model of engine.basicModels()) {
  const format = engine.basicFormat(model)
  const wav = engine.encodeBasic(model, 'TEST', '10 PRINT "TEST"\n20 END')
  const restored = engine.decodeBasic(model, wav)
  const samples = wav.subarray(44,44+new DataView(wav.buffer,wav.byteOffset).getUint32(40,true))
  const basicStream = new engine.BasicStream(model,8000,1,8,samples.length,null)
  for (let i=0;i<samples.length;i+=997) basicStream.feed(samples.subarray(i,i+997),i)
  assert.deepEqual(basicStream.finish(),restored)
  const probe = new engine.BasicStream(model,8000,1,8,samples.length,null)
  probe.feed(samples,0)
  assert.equal(probe.finishSignal(),{OLD:2,S1:7,S2:39}[format])
  assert.deepEqual(probe.interpret(model),restored)
  probe.cancel()
  assert.throws(()=>probe.interpret(model))
  assert.equal(restored.name, 'TEST')
  assert.ok(restored.text.includes('"TEST"'))
  assert.deepEqual(engine.encodeBasic(model, restored.name, restored.text), wav)
  assert.throws(() => engine.decodeBasic(model, wav.slice(0,-1)))
  capabilities.push({model, format, kind:'basic', directions:both, pcm, streaming:true, inputPcm:{sampleRates:[8000,16000,24000,32000,44100,48000],bits:[8,16],channels:[1,2]}, meta:['name','size']})
  if (format === 'OLD' && model !== 'pc-1245') {
    assert.throws(() => engine.encodeBin(model,'ROM',0,new Int8Array(1)))
    continue
  }
  const bin = Int8Array.from({length:121}, (_,i) => i * 73)
  const recording = engine.encodeBin(model, 'ROM', 0xff87, bin)
  // This fixture uses our own PCM writer. Find data by walking RIFF chunks.
  const view = new DataView(recording.buffer, recording.byteOffset, recording.byteLength)
  let offset = 12
  while (view.getUint32(offset) !== 0x64617461) {
    const length = view.getUint32(offset + 4, true)
    offset += 8 + length + (length & 1)
  }
  const count = view.getUint32(offset + 4, true)
  const data = recording.subarray(offset + 8, offset + 8 + count)
  const stream = new engine.BinStream(model,8000,1,8,count,null)
  for (let i=0; i<count; i+=997) stream.feed(data.subarray(i,i+997),i)
  const decoded = stream.finish()
  assert.deepEqual(decoded.bytes, bin)
  assert.equal(decoded.startAddress, 0xff87)
  assert.equal(decoded.endAddress, 0xffff)
  assert.equal(decoded.name, 'ROM')
  capabilities.push({model,format:format==='OLD'?'OLD':'S1',kind:'bin',directions:both,pcm,
    streaming:true,inputPcm:{sampleRates:[8000,16000,24000,32000,44100,48000],bits:[8,16],channels:[1,2]},
    meta:['name','startAddress','endAddress','size']})
}
assert.equal(capabilities.length,25)
// OLD has 304 samples per transfer byte. Test the optional final 0F
// independently of the writer, with F0 (raw 0F) inside the body as well.
{
  const id='pc-1245'
  const bytes=Int8Array.from({length:81},(_,i)=>i===80?0xf0:i)
  const pcm=engine.encodeBin(id,'TEST123',0xffaf,bytes).slice(44)
  const marker=pcm.slice(-304)
  const sample=new Int8Array(pcm.length+304)
  sample.set(pcm); sample.set(marker,pcm.length)
  function read(data,rate=8000){
    const decoder=new engine.BinStream(id,rate,1,8,data.length,0)
    for(let i=0;i<data.length;i+=127)decoder.feed(data.subarray(i,i+127),i)
    return decoder.finish()
  }
  assert.deepEqual(read(sample).bytes,bytes)
  assert.equal(read(pcm).name,'TEST123')
  sample.set(pcm.slice(16384,16384+304),pcm.length)
  assert.throws(()=>read(sample),/TRAILING_DATA/)
  assert.throws(()=>read(pcm.slice(0,-304)),/TRUNCATED_INPUT/)
  assert.throws(()=>engine.encodeBin(id,'ROM',0xffb0,bytes),/ADDRESS_RANGE/)
  assert.throws(()=>engine.encodeBin(id,'ROM',0,new Int8Array(0)),/ADDRESS_RANGE/)
}
add('sharp.js', `globalThis.SharpConverter = Object.freeze({
  ...globalThis['sharp-s1'],
  ${direct ? `BinStream: class {
    constructor(model,rate,channels,bits,frames,ch) {
      const api=globalThis['sharp-s1'];
      if (model!=="pc-1245" && (rate===44100 || rate===48000) && bits===16 && ch!=null)
        return new api.DirectBinStream(model,rate,channels,bits,frames,ch);
      return new api.BinStream(model,rate,channels,bits,frames,ch);
    }
  },` : ''}getVersion: () => (${JSON.stringify(version)}),
  capabilities: () => (${JSON.stringify(capabilities)})
});\n`)
const manifest = {...version, entry:'sharp.js', files, capabilities, verification:'synthetic-only',
  changes:version.dirty ? 'S1 BIN probe, S2 streaming, S3 BASIC and JS exports. Local testing only.' : undefined}
fs.writeFileSync(directory+'manifest.json', JSON.stringify(manifest, null, 2)+'\n')
console.log('Verified 14 BASIC, PC-1245 OLD BIN and 10 S1 BIN models:', hash(fs.readFileSync(directory+'manifest.json')))
