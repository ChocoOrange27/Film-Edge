"""Extract SpektraLab's data verbatim; no film/print profile data is used.

Source: JamesQiu2005/SpektraLab f61769b6779632497cb9c457945326c8de45436e.
Generated tables keep the upstream GPL-3.0-or-later licence.
"""
from pathlib import Path
import re, json

ROOT = Path(__file__).resolve().parents[1]
BASE = ROOT / 'third_party/SpektraLab'
swift = (BASE/'app/SpektraLab/Sources/FilmEdge/FilmGeometry.swift').read_text()
stock_src = (BASE/'app/SpektraLab/Sources/FilmEdge/FilmEdgeStock.swift').read_text()
engine = (BASE/'engine/src/pipeline/overscan.cpp').read_text()

def section(text, name):
    start = text.index('static let '+name)
    start = text.index('= [', start) + 2
    level, quoted, esc = 0, False, False
    for i in range(start, len(text)):
        c = text[i]
        if esc:
            esc = False
        elif c == '\\' and quoted:
            esc = True
        elif c == '"':
            quoted = not quoted
        elif not quoted:
            if c == '[': level += 1
            if c == ']':
                level -= 1
                if level == 0: return text[start:i+1]
    raise ValueError(name)

def char_table(name):
    s = section(swift, name)
    return {char: json.loads(rows) for char, rows in re.findall(r'\("(.)",\s*(\[[^\]]*\])\)', s)}

tables = {n: char_table(n+'Table') for n in ['names','numbers','small']}
bits = swift[swift.index('enum Face5x7'):swift.index('struct DotFace')]
tables['matrix57'] = {ch:[int(v.strip(),16) for v in row.split(',')] for ch,row in re.findall(r'\("(.)",\s*\[([^\]]+)\]\)', bits)}
for name in ['namesRoman2','namesRoman3','tinyTable','arrow','tack']:
    tables[name] = json.loads(section(swift,name).replace(',\n    ]','\n    ]'))

formats = []
labels = {'135':'135 全画幅','135_half':'135 半格','120_645':'120 · 6×4.5','120_6x6':'120 · 6×6','120_6x7':'120 · 6×7','120_6x8':'120 · 6×8','120_6x9':'120 · 6×9','135_xpan':'XPan 宽幅','120_6x12':'120 · 6×12','120_6x17':'120 · 6×17','135_sprocket':'135 全片宽','8_super':'Super 8','16_super':'Super 16','35_4perf':'35 mm · 4 孔','65_5perf':'65 mm · 5 孔','65_15perf':'65 mm · 15 孔'}
fmt_src = engine[engine.index('constexpr Format kFormats'):engine.index('constexpr const char* kFormatNames')]
for m in re.finditer(r'\{"([^"]+)",\s*([\d.]+),\s*([\d.]+),\s*([\d.]+),\s*(true|false),\s*"([^"]+)"\}', fmt_src):
    key,film,across,along,perf,fams=m.groups()
    formats.append(dict(id=key,label=labels[key],film=float(film),across=float(across),along=float(along),perforated=perf=='true',families=fams.split(),group='120' if key.startswith('120') else ('135' if key.startswith('135') else 'cine')))

looks = {}
look_src=stock_src[stock_src.index('static let table: [String: EdgeLook]'):stock_src.index('static func of(')]
look_entries=[]
for match in re.finditer(r'"([^"]+)": EdgeLook\(',look_src):
    start=match.end()
    depth=1
    for end in range(start,len(look_src)):
        if look_src[end]=='(': depth+=1
        if look_src[end]==')': depth-=1
        if depth==0:
            look_entries.append((match.group(1),look_src[start:end]))
            break
for key, params in look_entries:
    item = {'k135':'kodak','k120':'kodak','ink135':[1,.80,.50],'ink120':[1,.80,.55]}
    for field,value in re.findall(r'(k135|k120):\s*\.(\w+)',params): item[field]=value
    for field,value in re.findall(r'(dx):\s*(\d+)',params): item[field]=int(value)
    for field,value in re.findall(r'(lightNumbers|nameBlocks|stripes):\s*(true|false)',params): item[field]=value=='true'
    for field,value in re.findall(r'(code):\s*"([^"]*)"',params): item[field]=value
    for field,value in re.findall(r'(ink135|ink120):\s*\(([^)]+)\)',params): item[field]=[float(v.strip()) for v in value.split(',')]
    looks[key]=item
words_src=stock_src[stock_src.index('enum EdgeWords'):stock_src.index('extension FilmEdgeSettings')]
words={k:[a,b] for k,a,b in re.findall(r'"([^"]+)":\s*\("([^"]+)",\s*"([^"]+)"\)',words_src)}
catalog=json.loads((BASE/'app/SpektraLab/Resources/StockCatalog.json').read_text())['stocks']
stocks=[]
for stock in catalog:
    if stock.get('stage') != 'filming': continue
    stock={k:v for k,v in stock.items() if k in ['id','name','shortName','kind','iso','swatch','type','use']}
    stock['look']=looks.get(stock['id'],{'k135':'kodak','k120':'kodak','ink135':[1,.8,.5],'ink120':[1,.8,.55]})
    stock['edgeWords']=words.get(stock['id'],[stock['name'].split('(')[0].strip().upper()]*2)
    stocks.append(stock)
data={'source':'JamesQiu2005/SpektraLab','revision':'f61769b6779632497cb9c457945326c8de45436e','license':'GPL-3.0-or-later','formats':formats,'stocks':stocks,'faces':tables}
out=ROOT/'src/upstream-data.json'
out.write_text(json.dumps(data,ensure_ascii=False,separators=(',',':'))+'\n')
print(f'Extracted {len(formats)} formats, {len(stocks)} stocks, {sum(len(tables[n]) for n in ["names","numbers","small","matrix57"])} glyphs → {out.relative_to(ROOT)}')
