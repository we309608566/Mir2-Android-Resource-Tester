package com.example.mir2tester
import android.graphics.Bitmap
import android.content.ContentResolver
import androidx.documentfile.provider.DocumentFile
import java.io.ByteArrayOutputStream
import java.io.File
/** SAF adapter around the native Java WIX/WIL decoder. */
class WilDecoder(private val resolver: ContentResolver, private val wixFile: DocumentFile, private val wilFile: DocumentFile) {
 data class ImageInfo(val index:Int,val width:Int,val height:Int,val offsetX:Int,val offsetY:Int,val bits:Int)
 data class LibraryInfo(val title:String,val count:Int,val colorCount:Int,val paletteSize:Int,val images:List<ImageInfo>)
 private var engine:Mir2WixWilReader?=null
 var info:LibraryInfo?=null; private set
 fun load(maxBytes:Int=128*1024*1024):LibraryInfo {
  val wix=readAll(wixFile,32*1024*1024)
  val wilPath=File(wilFile.uri.path ?: throw IllegalArgumentException("无法解析本地 WIL 路径：${wilFile.name}"))
  require(wilPath.length()<=maxBytes){"文件过大：${wilFile.name}（${wilPath.length()} 字节）"}
  val reader=Mir2WixWilReader.open(wix,wilPath,Mir2Palette.rgba())
  val images=ArrayList<ImageInfo>(reader.imageCount())
  for(i in 0 until reader.imageCount()){val im=reader.imageInfo(i);images.add(if(im==null) ImageInfo(i,0,0,0,0,0) else ImageInfo(i,im.width,im.height,im.px,im.py,im.bits))}
  engine=reader
  val result=LibraryInfo(wixFile.name?:"WIL",reader.imageCount(),256,1024,images);info=result;return result
 }
 fun decode(index:Int):Bitmap {
  val decoder=engine?:throw IllegalStateException("请先加载 WIL/WIX")
  return decoder.decode(index)?:Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888)
 }
 private fun readAll(file:DocumentFile,maxBytes:Int):ByteArray {
  require(file.exists()&&file.isFile){"文件不存在：${file.name}"};require(file.length()<=maxBytes){"文件过大：${file.name}（${file.length()} 字节）"}
  val input=resolver.openInputStream(file.uri)?:throw IllegalArgumentException("无法打开文件：${file.name}")
  input.use { val out=ByteArrayOutputStream();val buf=ByteArray(65536);while(true){val n=it.read(buf);if(n<0)break;require(out.size().toLong()+n<=maxBytes){"读取超过大小限制：${file.name}"};out.write(buf,0,n)};return out.toByteArray() }
 }
}