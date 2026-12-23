import Foundation
import ImageIO

let frames = URL(fileURLWithPath: CommandLine.arguments[1])
let target = URL(fileURLWithPath: CommandLine.arguments[2])
let ticks = stride(from: 0, to: 2400, by: 40)
let dest = CGImageDestinationCreateWithURL(target as CFURL, "com.compuserve.gif" as CFString, 60, nil)!
CGImageDestinationSetProperties(dest, [kCGImagePropertyGIFDictionary:
    [kCGImagePropertyGIFLoopCount: 0]] as CFDictionary)
for ms in ticks {
    let url = frames.appendingPathComponent("frame\(ms).png")
    let source = CGImageSourceCreateWithURL(url as CFURL, nil)!
    let image = CGImageSourceCreateImageAtIndex(source, 0, nil)!
    CGImageDestinationAddImage(dest, image, [kCGImagePropertyGIFDictionary:
        [kCGImagePropertyGIFDelayTime: 0.04]] as CFDictionary)
}
precondition(CGImageDestinationFinalize(dest))
let result = CGImageSourceCreateWithURL(target as CFURL, nil)!
precondition(CGImageSourceGetCount(result) == 60)
