'use strict'
const {createInterface}=require('node:readline')
function piText(proc,emit,onEvent){
  let text=''
  createInterface({input:proc.stdout}).on('line',line=>{
    let event
    try{event=JSON.parse(line)}catch{return}
    onEvent?.(event)
    const part=event.assistantMessageEvent
    if(event.type==='message_update'&&part?.type==='text_delta'){
      text=(text+part.delta).slice(-16000)
      emit(text)
    }
  })
  return ()=>text
}
function channel(){
  const clients=new Set(),live=new Map()
  function publish(id,content){
    const value={id,...content}
    if(content.done)live.delete(id)
    else live.set(id,value)
    for(const client of clients)client(value)
  }
  function subscribe(res,id,following){
    res.writeHead(200,{'Content-Type':'application/x-ndjson; charset=utf-8','Cache-Control':'no-store'})
    res.write('{}\n')
    const write=value=>{
      if(res.destroyed||res.writableEnded)return
      if(value.id!==id&&!(id==='hub'&&following(value.id)))return
      if(res.writableLength>256000){res.end();return}
      res.write(JSON.stringify(value)+'\n')
    }
    clients.add(write)
    for(const item of live.values())write(item)
    const beat=setInterval(()=>res.write('{}\n'),5000)
    res.once('close',()=>{clients.delete(write);clearInterval(beat)})
  }
  return {publish,subscribe}
}
module.exports={piText,channel}
