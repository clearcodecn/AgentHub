'use strict'
module.exports=function jpeg(image){
  if(typeof image!=='string'||image.length>2796204||!image.startsWith('/9j/')||
      image.length%4||!/^[A-Za-z0-9+/]+={0,2}$/.test(image))throw Error('请上传不超过 2 MB 的 JPEG 图片')
  const bytes=Buffer.from(image,'base64')
  if(bytes.length<32||bytes.length>2097152||bytes.readUInt16BE(bytes.length-2)!==0xffd9)
    throw Error('图片过大或不完整')
  return bytes
}
