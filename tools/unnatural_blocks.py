"""Lists every block that world generation never places. Rerun for a new Minecraft version:

    python3 tools/unnatural_blocks.py <deobfuscated minecraft jar> <javap> > src/main/resources/assets/basehunter/unnatural_blocks.txt

A block counts as natural if a structure template, a worldgen JSON file or the worldgen code mentions it.
"""
import gzip
import re
import subprocess
import sys
import zipfile

jar, javap = sys.argv[1:3]
z = zipfile.ZipFile(jar)
names = z.namelist()
blocks = {n.split('/')[-1][:-5] for n in names if n.startswith('assets/minecraft/blockstates/') and n.endswith('.json')}
natural = set()
for n in names:
    if n.startswith('data/minecraft/structure/') and n.endswith('.nbt'):
        data = gzip.decompress(z.read(n))
    elif n.startswith('data/minecraft/worldgen/') and n.endswith('.json'):
        data = z.read(n)
    else:
        continue
    natural.update(m.decode() for m in re.findall(rb'minecraft:([a-z0-9_]+)', data))
classes = [n[:-6].replace('/', '.') for n in names if n.startswith('net/minecraft/world/level/levelgen/') and n.endswith('.class')]
classes.append('net.minecraft.data.worldgen.SurfaceRuleData')
for i in range(0, len(classes), 150):
    code = subprocess.run([javap, '-p', '-c', '-cp', jar] + classes[i:i + 150], capture_output=True, text=True).stdout
    natural.update(m.lower() for m in re.findall(r'Blocks\.([A-Z0-9_]+):', code))

# Placed through a block tag, or able to appear with no player around (growth, mobs, ageing copper).
appears = re.compile(r'coral|eyeblossom|^(exposed|weathered|oxidized)_|^(bubble_column|frogspawn|turtle_egg|sniffer_egg|'
                     r'frosted_ice|sculk|resin_clump|golden_dandelion|bamboo_sapling|powder_snow_cauldron|sponge|infested_.*)$')
# Not real placeable blocks.
technical = re.compile(r'^(item_frame|glow_item_frame|light|void_air|moving_piston|test_.*|.*command_block)$')
# Left behind by fights, not bases.
pvp = {'respawn_anchor', 'player_head', 'player_wall_head'}

for b in sorted(blocks - natural - pvp):
    if not appears.search(b) and not technical.search(b):
        print(b)
