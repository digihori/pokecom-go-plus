from pathlib import Path
import subprocess,base64,json
s=Path('base.c').read_text()
a=s.index('    if (locked && changes')
b=s.index('    polarity=(signs',a)
i=s.index('    // A shortened')
j=s.index('static int firstPulse',i)
variants={'zero':s[:a]+'    checksum+=changes^(changes>>32);\n'+s[b:],'period':s[:i]+'    checksum+=first+value;\n}\n'+s[j:],'full':s,'fast':Path('new.c').read_text()}
mods={}
for k,v in variants.items():
 Path(k+'.c').write_text('#pragma clang diagnostic ignored "-Wunused-function"\nstatic unsigned checksum;\n'+v+'\nEXPORT(sum) unsigned sum(void){return checksum+count;}\n')
 subprocess.run(['sh','compile-signal.sh',k],check=True)
 mods[k]=base64.b64encode(Path('build/'+k+'.wasm').read_bytes()).decode()
Path('mobile-profile.mjs').write_text(Path('probe.mjs').read_text().replace('MODULES',json.dumps(mods)))
