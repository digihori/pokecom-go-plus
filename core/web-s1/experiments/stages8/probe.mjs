// Test-only Worker. Same File reader and unmodified SHARP engine as the local site.
import "./engine/sharp/kotlin-kotlin-stdlib.js";
import "./engine/sharp/sharp-s1.js";
import "./engine/sharp/sharp.js";
import {wave,slices} from "./wave.mjs";

self.onmessage=async ({data:{file,noisy}})=>{
    try {
        const pcm=await wave(file);
        const {sampleRate:rate,totalFrames,blockAlign}=pcm.fmt;
        const modules=Object.entries(MODULES).map(([name,x])=>[name,new WebAssembly.Module(Uint8Array.from(atob(x),c=>c.charCodeAt(0)))]);
        const blocks=[];
        for(let i=0;i<16;i++)blocks.push(await pcm.read(4500*rate+137+i*65536,65536));
        for(const skip of [0,4])for(let r=0;r<6;r++)for(const [name,mod] of (r%2?[...modules].reverse():modules)){
            const instances=Array.from({length:4},()=>{
                const a=new WebAssembly.Instance(mod).exports;
                return [a,new Int8Array(a.memory.buffer,a.inputPtr(),262144)];
            });
            for(const [a,d] of instances)for(let i=0;i<skip;i++){
                d.set(blocks[i]);
                if(a.push(rate,2,1,i*65536,65536))throw Error();
            }
            const t=performance.now();
            for(const [a,d] of instances)for(let i=skip;i<16;i++){
                d.set(blocks[i]);
                if(a.push(rate,2,1,i*65536,65536))throw Error();
            }
            const elapsed=performance.now()-t;
            postMessage({event:(skip?"body-":"step-")+name,r,elapsed,sum:instances[0][0].sum()});
        }
        postMessage({event:"profile-done"});
    } catch {postMessage({event:"profile-error"})}
};
