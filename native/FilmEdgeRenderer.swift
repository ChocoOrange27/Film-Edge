// Film Edge native material worker, GPL-3.0-or-later.
// CoreText glyph placement follows SpektraLab FilmGeometry.EdgeType and
// overscan.cpp rasterize_group; GPU geometry is its unmodified Metal source.
import Foundation
import CoreGraphics
import CoreText
import CoreImage
import Metal
import ImageIO
import UniformTypeIdentifiers

enum RenderError: Error, CustomStringConvertible {
    case message(String)
    var description:String { if case .message(let text)=self { return text }; return "Render error" }
}
func send(_ value:[String:Any]) {
    if let data=try? JSONSerialization.data(withJSONObject:value,options:[.sortedKeys]) {
        FileHandle.standardOutput.write(data);FileHandle.standardOutput.write(Data([10]))
    }
}
func number(_ value:Any?,_ fallback:Double=0)->Double { (value as? NSNumber)?.doubleValue ?? fallback }
let colourSpace=CGColorSpace(name:CGColorSpace.sRGB)!

final class SurfaceRenderer {
    let device:MTLDevice,queue:MTLCommandQueue,pipeline:MTLComputePipelineState,ci:CIContext
    init() throws {
        guard let d=MTLCreateSystemDefaultDevice(),let q=d.makeCommandQueue() else { throw RenderError.message("Metal device unavailable") }
        device=d;queue=q
        let source=try String(contentsOfFile:CommandLine.arguments[1],encoding:.utf8)+"\n"+String(contentsOfFile:CommandLine.arguments[2],encoding:.utf8)
        let options=MTLCompileOptions()
        if #available(macOS 15.0,*) { options.mathMode = .safe } else { options.fastMathEnabled=false }
        let library=try d.makeLibrary(source:source,options:options)
        guard let fn=library.makeFunction(name:"fe_surface") else { throw RenderError.message("Surface kernel missing") }
        pipeline=try d.makeComputePipelineState(function:fn)
        ci=CIContext(mtlDevice:d,options:[.cacheIntermediates:false,.workingColorSpace:NSNull(),.outputColorSpace:colourSpace])
    }
    func textPath(_ mark:[String:Any])->CGPath {
        let out=CGMutablePath(),text=mark["text"] as? String ?? "",weight=mark["weight"] as? String ?? "bold"
        let name=mark["nativeFont"] as? String ?? mark["font"] as? String ?? (weight=="regular" ? "HelveticaNeue" : weight=="medium" ? "HelveticaNeue-Medium" : "HelveticaNeue-Bold")
        let size=number(mark["nativeSizeMM"],number(mark["sizeMM"],1)),tracking=number(mark["trackingMM"]),hs=number(mark["nativeHscale"],number(mark["hscale"],1)),s=number(mark["s"]),t=number(mark["t"])
        let font=CTFontCreateWithName(name as CFString,size,nil)
        let attrs:[NSAttributedString.Key:Any]=[NSAttributedString.Key(kCTFontAttributeName as String):font,NSAttributedString.Key(kCTKernAttributeName as String):tracking]
        let line=CTLineCreateWithAttributedString(NSAttributedString(string:text,attributes:attrs))
        let runs=CTLineGetGlyphRuns(line) as? [CTRun] ?? []
        for run in runs {
            let n=CTRunGetGlyphCount(run);if n==0 {continue}
            var glyphs=[CGGlyph](repeating:0,count:n),positions=[CGPoint](repeating:.zero,count:n)
            CTRunGetGlyphs(run,CFRange(location:0,length:n),&glyphs);CTRunGetPositions(run,CFRange(location:0,length:n),&positions)
            let attributes=CTRunGetAttributes(run) as NSDictionary
            let runFont=attributes[kCTFontAttributeName as String] as! CTFont
            for i in 0..<n {
                if let path=CTFontCreatePathForGlyph(runFont,glyphs[i],nil) {
                    var transform=CGAffineTransform(a:hs,b:0,c:0,d:-1,tx:s+positions[i].x*((mark["scaleAdvances"] as? Bool ?? false) ? hs:1),ty:t-positions[i].y)
                    if let placed=path.copy(using:&transform) {out.addPath(placed)}
                }
            }
        }
        return out
    }
    func maskTexture(_ marks:[[String:Any]],_ request:[String:Any],date:Bool=false) throws -> MTLTexture {
        let width=Int(number(request["width"])),height=Int(number(request["height"]))
        let tw=marks.isEmpty ? 1:width,th=marks.isEmpty ? 1:height
        let descriptor=MTLTextureDescriptor.texture2DDescriptor(pixelFormat:.rgba8Unorm,width:tw,height:th,mipmapped:false)
        descriptor.usage = .shaderRead;descriptor.storageMode = .shared
        guard let texture=device.makeTexture(descriptor:descriptor) else {throw RenderError.message("Mask texture allocation failed")}
        var pixels=[UInt8](repeating:0,count:tw*th*4)
        if marks.isEmpty { pixels.withUnsafeBytes{texture.replace(region:MTLRegionMake2D(0,0,1,1),mipmapLevel:0,withBytes:$0.baseAddress!,bytesPerRow:4)};return texture }
        let widthMM=number(request["widthMM"]),heightMM=number(request["heightMM"])
        let m=request["matrix"] as? [Double] ?? [1,0,0,1,0,0]
        try pixels.withUnsafeMutableBytes { raw in
            guard let ctx=CGContext(data:raw.baseAddress,width:width,height:height,bitsPerComponent:8,bytesPerRow:width*4,space:colourSpace,bitmapInfo:CGImageAlphaInfo.premultipliedLast.rawValue) else {throw RenderError.message("Text mask context failed")}
            ctx.setAllowsAntialiasing(true);ctx.setShouldAntialias(true)
            ctx.translateBy(x:0,y:CGFloat(height));ctx.scaleBy(x:CGFloat(width)/widthMM,y:-CGFloat(height)/heightMM)
            ctx.concatenate(CGAffineTransform(a:m[0],b:m[1],c:m[2],d:m[3],tx:m[4],ty:m[5]))
            for mark in marks {
                let rgb=mark["rgb"] as? [Double] ?? [1,1,1],gain=number(mark["gain"],1)
                ctx.setFillColor(red:rgb[0],green:rgb[1],blue:rgb[2],alpha:gain)
                switch mark["type"] as? String {
                case "circle":let s=number(mark["s"]),t=number(mark["t"]),r=number(mark["r"]);ctx.fillEllipse(in:CGRect(x:s-r,y:t-r,width:2*r,height:2*r))
                case "poly":
                    let pts=mark["points"] as? [Double] ?? [];if pts.count<6 {continue}
                    ctx.beginPath();ctx.move(to:CGPoint(x:pts[0],y:pts[1]));for i in stride(from:2,to:pts.count-1,by:2){ctx.addLine(to:CGPoint(x:pts[i],y:pts[i+1]))};ctx.closePath();ctx.fillPath()
                default:ctx.addPath(textPath(mark));ctx.fillPath()
                }
            }
            guard let image=ctx.makeImage() else {throw RenderError.message("Text mask image failed")}
            let input=CIImage(cgImage:image),extent=CGRect(x:0,y:0,width:width,height:height)
            let px=widthMM/Double(width)
            var softened:CIImage
            if date {
                let core=input.applyingFilter("CIGaussianBlur",parameters:[kCIInputRadiusKey:0.018/px])
                let tail=input.applyingFilter("CIGaussianBlur",parameters:[kCIInputRadiusKey:0.09/px])
                func weight(_ image:CIImage,_ w:Double)->CIImage {image.applyingFilter("CIColorMatrix",parameters:["inputRVector":CIVector(x:w,y:0,z:0,w:0),"inputGVector":CIVector(x:0,y:w,z:0,w:0),"inputBVector":CIVector(x:0,y:0,z:w,w:0),"inputAVector":CIVector(x:0,y:0,z:0,w:w)])}
                softened=weight(core,0.70).applyingFilter("CIAdditionCompositing",parameters:[kCIInputBackgroundImageKey:weight(tail,0.30)])
            } else {softened=input.applyingFilter("CIGaussianBlur",parameters:[kCIInputRadiusKey:number(request["blurMM"],0.022)/px])}
            softened=softened.cropped(to:extent)
            // Render into a separate buffer: CI can still read the source CGImage.
            var blurred=[UInt8](repeating:0,count:width*height*4)
            blurred.withUnsafeMutableBytes{ci.render(softened,toBitmap:$0.baseAddress!,rowBytes:width*4,bounds:extent,format:.RGBA8,colorSpace:colourSpace)}
            blurred.withUnsafeBytes{texture.replace(region:MTLRegionMake2D(0,0,width,height),mipmapLevel:0,withBytes:$0.baseAddress!,bytesPerRow:width*4)}
        }
        return texture
    }
    func png(_ buffer:MTLBuffer,width:Int,height:Int,gray:Bool,url:URL) throws {
        let count=width*height*(gray ? 1:4),data=Data(bytes:buffer.contents(),count:count)
        guard let provider=CGDataProvider(data:data as CFData),let image=CGImage(width:width,height:height,bitsPerComponent:8,bitsPerPixel:gray ? 8:32,bytesPerRow:width*(gray ? 1:4),space:gray ? CGColorSpaceCreateDeviceGray():colourSpace,bitmapInfo:CGBitmapInfo(rawValue:gray ? CGImageAlphaInfo.none.rawValue:CGImageAlphaInfo.last.rawValue),provider:provider,decode:nil,shouldInterpolate:false,intent:.defaultIntent),let dest=CGImageDestinationCreateWithURL(url as CFURL,UTType.png.identifier as CFString,1,nil) else {throw RenderError.message("Surface PNG could not be created")}
        CGImageDestinationAddImage(dest,image,nil);guard CGImageDestinationFinalize(dest) else {throw RenderError.message("Surface PNG write failed")}
    }
    func render(_ request:[String:Any]) throws -> [String:Any] {
        let w=Int(number(request["width"])),h=Int(number(request["height"]))
        guard w>0,h>0,w*h<=180000000 else {throw RenderError.message("Invalid surface dimensions")}
        let floats=(request["params"] as? [Double] ?? []).map(Float.init),surface=(request["surface"] as? [Double] ?? []).map(Float.init)
        guard floats.count==313,surface.count==8 else {throw RenderError.message("Invalid surface parameter block")}
        let dateMarks=request["date"] as? [[String:Any]] ?? []
        let ink=try maskTexture(request["edge"] as? [[String:Any]] ?? [],request),date=try maskTexture(dateMarks,request,date:true)
        let hasHoles = floats[83] > 0.5, transparent = surface[0] > 0.5
        let renderFilm = hasHoles && transparent
        let renderForeground = (hasHoles && !transparent) || (!dateMarks.isEmpty && (w > 1 || h > 1))
        let params=floats.withUnsafeBytes{device.makeBuffer(bytes:$0.baseAddress!,length:$0.count,options:.storageModeShared)}!
        let extra=surface.withUnsafeBytes{device.makeBuffer(bytes:$0.baseAddress!,length:$0.count,options:.storageModeShared)}!
        guard let bg=device.makeBuffer(length:w*h*4,options:.storageModeShared),let fg=device.makeBuffer(length:renderForeground ? w*h*4 : 4,options:.storageModeShared),let pic=device.makeBuffer(length:w*h,options:.storageModeShared),let body=device.makeBuffer(length:renderFilm ? w*h : 1,options:.storageModeShared),let command=queue.makeCommandBuffer(),let encoder=command.makeComputeCommandEncoder() else {throw RenderError.message("Surface buffer allocation failed")}
        encoder.setComputePipelineState(pipeline);encoder.setBuffer(params,offset:0,index:0);encoder.setBuffer(extra,offset:0,index:1);encoder.setBuffer(bg,offset:0,index:2);encoder.setBuffer(fg,offset:0,index:3);encoder.setBuffer(pic,offset:0,index:4);encoder.setBuffer(body,offset:0,index:5);encoder.setTexture(ink,index:0);encoder.setTexture(date,index:1)
        encoder.dispatchThreads(MTLSize(width:w,height:h,depth:1),threadsPerThreadgroup:MTLSize(width:8,height:8,depth:1));encoder.endEncoding();command.commit();command.waitUntilCompleted()
        if let error=command.error {throw error}
        let directory=URL(fileURLWithPath:request["directory"] as? String ?? "",isDirectory:true)
        try FileManager.default.createDirectory(at:directory,withIntermediateDirectories:true)
        var files:[(String,MTLBuffer,Bool)]=[("background",bg,false),("picture",pic,true)]
        if renderForeground {files.append(("foreground",fg,false))}
        if renderFilm {files.append(("film",body,true))}
        var output:[String:Any]=["id":request["id"] ?? "","gpu":device.name,"width":w,"height":h]
        for(name,buffer,gray) in files {let url=directory.appendingPathComponent(name+".png");try png(buffer,width:w,height:h,gray:gray,url:url);output[name]=url.path}
        ci.clearCaches()
        return output
    }
}
do {
    let renderer=try SurfaceRenderer()
    send(["event":"ready","gpu":renderer.device.name,"home":NSHomeDirectory(),"cache":FileManager.default.urls(for:.cachesDirectory,in:.userDomainMask).first?.path ?? ""])
    while let line=readLine() {
        autoreleasepool {
            var id:Any=""
            do {guard let data=line.data(using:.utf8),let request=try JSONSerialization.jsonObject(with:data) as? [String:Any] else {throw RenderError.message("Invalid render request")};id=request["id"] ?? "";let start=Date();var result=try renderer.render(request);result["seconds"]=Date().timeIntervalSince(start);send(result)}
            catch {send(["id":id,"error":String(describing:error)])}
        }
    }
} catch {send(["event":"error","error":String(describing:error)]);exit(1)}
