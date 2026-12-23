const test=require('node:test'),assert=require('node:assert/strict')
const {listThreads}=require('./session-groups.cjs')
test('Orca 按来源独立分组，超过一页时补齐普通会话',async()=>{
  const other=Array.from({length:80},(_,id)=>({id:'o'+id,originator:'orca_desktop',name:'Home'}))
  const normal=Array.from({length:80},(_,id)=>({id,originator:'codex-tui',name:'Orca'}))
  const data=await listThreads(async(method,p)=>{
    assert.equal(method,'thread/list')
    return p.cursor?{data:normal.slice(79)}:{data:[...other,...normal.slice(0,79),{id:"o81",originator:"orca_desktop"}],nextCursor:"more"}
  })
  assert.deepEqual(data,[...normal,...other])
})
