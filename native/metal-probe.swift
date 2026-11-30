import Foundation
import Metal
guard let device = MTLCreateSystemDefaultDevice() else { print("Metal device unavailable"); exit(2) }
let source = try String(contentsOfFile: CommandLine.arguments[1], encoding: .utf8)
let options=MTLCompileOptions()
if #available(macOS 15.0, *) { options.mathMode = .safe } else { options.fastMathEnabled=false }
let library = try device.makeLibrary(source: source, options: options)
print("Metal ready: \(device.name), kernels: \(library.functionNames.count)")
