from pathlib import Path
import subprocess,base64,json
s=Path('base.c').read_text()
a=s.index('    unsigned state=(locked')
b=s.index('    polarity=(y',a)
i=s.index('    // A shortened')
j=s.index('static int firstPulse',i)
variants={'zero':s[:a]+'''    Mask mix=left+right;
    checksum+=mix^(mix>>32);
    edge=at+127;
'''+s[b:],'period':s[:i]+'    checksum+=first+value;\n}\n'+s[j:],'full':s}
new=Path('new.c').read_text()
# Swap only the high-byte extraction functions between the two versions.
marker='// One instance has a fixed rate'
variants['pack']=new[:new.index(marker)]+s[s.index(marker):]
variants['raw']=s[:s.index(marker)]+new[new.index(marker):]
variants['both']=new
mods={}
for k,v in variants.items():
 Path(k+'.c').write_text('#pragma clang diagnostic ignored "-Wunused-function"\n#pragma clang diagnostic ignored "-Wunused-variable"\nstatic unsigned checksum;\n'+v+'\nEXPORT(sum) unsigned sum(void){return checksum+count;}\n')
 subprocess.run(['sh','compile-signal.sh',k],check=True)
 mods[k]=base64.b64encode(Path('build/'+k+'.wasm').read_bytes()).decode()
Path('mobile-profile.mjs').write_text(Path('probe.mjs').read_text().replace('MODULES',json.dumps(mods)))
