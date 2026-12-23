'use strict'
const origin='orca_desktop'
async function listThreads(rpc){
  // Local Codex exposes originator but rejects the originators filter.
  const normal=new Map(),orca=new Map()
  let cursor
  do{
    const page=await rpc('thread/list',{limit:160,sortKey:'updated_at',cursor})
    for(const t of page.data){
      const group=t.originator===origin?orca:normal
      if(group.size<80)group.set(t.id,t)
    }
    cursor=page.nextCursor
  }while(cursor&&(normal.size<80||orca.size<80))
  return [...normal.values(),...orca.values()]
}
module.exports={listThreads,origin}
