"""Build golden geometry fixtures from unmodified upstream layout/glyph code.

Only UI drawing methods and application state types are replaced with minimal
CLI scaffolding. The upstream layout, RNG, marks and date functions run as-is.
All compiler caches and products stay under the workspace.
"""
from pathlib import Path
import os, json, re, subprocess
ROOT=Path(__file__).resolve().parents[1]
BASE=ROOT/'third_party/SpektraLab/app/SpektraLab/Sources/FilmEdge'
work=ROOT/'.tmp/upstream-oracle';work.mkdir(parents=True,exist_ok=True)
cache=ROOT/'.cache/swift-module';cache.mkdir(parents=True,exist_ok=True)
data=json.loads((ROOT/'src/upstream-data.json').read_text())
names={'135':'f135','135_half':'half','120_645':'f645','120_6x6':'f6x6','120_6x7':'f6x7','120_6x8':'f6x8','120_6x9':'f6x9','135_xpan':'xpan','120_6x12':'f6x12','120_6x17':'f6x17','135_sprocket':'sprocket135','8_super':'super8','16_super':'cine16','35_4perf':'cine35','65_5perf':'cine65','65_15perf':'cine65x15'}
rows=[]
for f in data['formats']:
    fam=', '.join('.'+x for x in f['families'])
    rows.append(f'case .{names[f["id"]]}: return ({f["film"]}, {f["across"]}, {f["along"]}, {str(f["perforated"]).lower()}, [{fam}], {str(f["group"]=="cine").lower()})')
stub='''import Foundation
import CoreGraphics
import CoreText
struct PixelSize: Equatable, Sendable { var width: Int; var height: Int; var longEdge: Int { max(width,height) } }
enum FilmEdgeView { case strip, filed }
enum FilmEdgeGate: String { case auto, square, rounded, eared, kicked, shouldered }
enum FilmEdgeHoles { case white, black }
enum FilmEdgePerforation { case none, ks65; func on(_ f: FilmEdgeFormat) -> Self { f.is120 ? self : .none } }
enum DateBackFace { case lcd, dots, data }
enum DateBackPlacement { case frame, between }
enum DateBackCorner { case br, bl, tr, tl; var isRight: Bool { self == .br || self == .tr }; var isBottom: Bool { self == .br || self == .bl } }
struct CineGauge {
 var small=1.0, tTol=0.0, guided=0.0, mech=1.0, pitch=0.0, holeAlong=0.0, holeAcross=0.0, holeEdge=0.0, holeR=0.0
 var reg=0.0, advErr=0.0, advance=0.0
 var shape=0, rows=0, perfs=0, aspectLong=0, aspectShort=0
 var atLine=false, neighbours=false
}
enum EngineGauges { static func cine(_ f: FilmEdgeFormat) -> CineGauge? { nil } }
'''
stub+='enum FilmEdgeFormat: String, CaseIterable {\n'+''.join(f'case {names[f["id"]]} = "{f["id"]}"\n' for f in data['formats'])
stub+='var spec: (Double, Double, Double, Bool, [FilmEdgeGate], Bool) { switch self {\n'+'\n'.join(rows)+'\n} }\n'
stub+='''var filmWidthMM: Double { spec.0 }; var acrossMM: Double { spec.1 }; var alongMM: Double { spec.2 }
var isPerforated: Bool { spec.3 }; var families: [FilmEdgeGate] { spec.4 }; var isCine: Bool { spec.5 }; var is120: Bool { rawValue.hasPrefix("120_") }
}
'''
(work/'Stubs.swift').write_text(stub)
geom=(BASE/'FilmGeometry.swift').read_text().replace('import SwiftUI','')
a=geom.index('    // MARK: shapes, in film millimetres')
b=geom.index('// MARK: - type, as the engine sets it')
holes_start=geom.index('    var holes: [CGRect]')
holes_end=geom.index('    var holesPath:',holes_start)
geom=geom[:a]+geom[holes_start:holes_end]+'}\n\n'+geom[b:]
(work/'FilmGeometry.swift').write_text(geom)
stock=(BASE/'FilmEdgeStock.swift').read_text().replace('import SwiftUI','import Foundation')
stock=stock[:stock.index('    func ink(on format: FilmEdgeFormat) -> Color')]+ '}\n'
(work/'FilmEdgeStock.swift').write_text(stock)
(work/'FilmLayout.swift').write_text((BASE/'FilmLayout.swift').read_text())
main='''import Foundation
var results: [[String: Any]] = []
for f in FilmEdgeFormat.allCases where !f.isCine {
 for seed in [1,42,731] {
  for strip in [true,false] {
   var r=FilmEdgeRequest()
   r.format=f; r.mode=strip ? .strip : .filed; r.cameraSeed=seed; r.frameSeed=17
   r.frameNumber=8; r.stockID="fujifilm_velvia_100";r.edgeText="RVP100"
   r.frame=PixelSize(width:Int((f.alongMM*100).rounded()),height:Int((f.acrossMM*100).rounded()))
   if f == .sprocket135 { r.mode = .strip }
   guard let l=FilmLayout.layout(r) else { fatalError("No layout") }
   let m=l.filmToCanvas
   results.append([
     "format":f.rawValue,"view":strip ? "strip":"filed","cameraSeed":seed,"frameSeed":17,
     "image":["width":r.frame.width,"height":r.frame.height],
     "canvas":[l.canvas.width,l.canvas.height],"out":[l.out.width,l.out.height],
     "px":l.px,"filmW":l.filmW,"gateT0":l.gateT0,"gateAlong":l.gateAlong,"gateAcross":l.gateAcross,
     "gateR":l.gateR,"perfPhase":l.perfPhase,"scanRot":l.scanRot,"matrix":[m.a,m.b,m.c,m.d,m.tx,m.ty],
     "edgeCount":l.edge.count,"holes":l.holes.map{[$0.minX,$0.minY,$0.width,$0.height]}
   ])
  }
 }
}
let output=try JSONSerialization.data(withJSONObject:results,options:[.prettyPrinted,.sortedKeys])
FileHandle.standardOutput.write(output)
'''
(work/'main.swift').write_text(main)
env=os.environ.copy();env['TMPDIR']=str(ROOT/'.tmp');env['CLANG_MODULE_CACHE_PATH']=str(cache)
sources=[str(work/f) for f in ['Stubs.swift','FilmGeometry.swift','FilmEdgeStock.swift','FilmLayout.swift','main.swift']]
subprocess.run(['swiftc','-swift-version','5','-module-cache-path',str(cache),*sources,'-o',str(work/'oracle')],cwd=ROOT,env=env,check=True)
out=subprocess.check_output([str(work/'oracle')],cwd=ROOT,env=env)
target=ROOT/'tests/fixtures/upstream-layout.json';target.parent.mkdir(parents=True,exist_ok=True);target.write_bytes(out+b'\n')
print(f'Created {len(json.loads(out))} original-Swift golden cases: {target.relative_to(ROOT)}')
