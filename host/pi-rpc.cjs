'use strict'
const {piText}=require('./stream.cjs')
module.exports=function piRpc(proc,emit){
  const pending=new Map()
  let seq=0,running=false
  function closeIfIdle(){
    if(!running&&!pending.size&&!proc.stdin.writableEnded)proc.stdin.end()
  }
  const output=piText(proc,emit,event=>{
    if(event.type==='agent_start')running=true
    if(event.type==='agent_settled'){running=false;closeIfIdle()}
    if(event.type==='extension_ui_request'&&event.id&&['confirm','select','input','editor'].includes(event.method))
      proc.stdin.write(JSON.stringify({type:'extension_ui_response',id:event.id,cancelled:true})+'\n')
    if(event.type!=='response'||!pending.has(event.id))return
    if(event.success&&event.data?.disposition==='started')running=true
    pending.get(event.id)(event.success?null:Error(event.error||'Pi 未接收指令'))
    closeIfIdle()
  })
  function fail(){
    for(const done of pending.values())done(Error('Pi 连接已关闭，请检查会话'))
  }
  proc.on('error',fail)
  proc.stdin.on('error',fail)
  proc.on('close',fail)
  function send(message,image){
    return new Promise((resolve,reject)=>{
      if(!proc.stdin.writable)throw Error('Pi 本轮已结束，请重新发送')
      const id=String(++seq)
      const cmd={id,type:'prompt',message,streamingBehavior:'steer'}
      if(image)cmd.images=[{type:'image',data:image,mimeType:'image/jpeg'}]
      const timer=setTimeout(()=>{
        pending.get(id)(Error('Pi 接收超时，请核对会话'))
        closeIfIdle()
      },15000)
      pending.set(id,err=>{
        clearTimeout(timer);pending.delete(id)
        if(err)reject(err)
        else resolve()
      })
      proc.stdin.write(JSON.stringify(cmd)+'\n')
    })
  }
  return {send,output}
}
