'use strict'
const {createHmac,timingSafeEqual}=require('node:crypto')
const used=new Map()
module.exports=function verify(header,body,key){
  const match=/^(\d{13})\.([a-f0-9-]{36})\.([a-f0-9]{64})$/.exec(header)
  if(!match)return false
  const [,stamp,nonce,mac]=match, now=Date.now()
  if(Math.abs(now-Number(stamp))>120000||used.has(nonce))return false
  const expected=createHmac('sha256',key).update(stamp+'.'+nonce+'.').update(body).digest()
  if(!timingSafeEqual(expected,Buffer.from(mac,'hex')))return false
  for(const [id,end] of used)if(end<now)used.delete(id)
  used.set(nonce,Number(stamp)+120000)
  return true
}
