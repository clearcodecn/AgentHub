const test=require('node:test'),assert=require('node:assert/strict')
const {title,suggest,renamePi}=require('./rename.cjs')
const fs=require('node:fs'),os=require('node:os')
const row={title:'工单 #1001',project:'demo'}
test('简写客户端版本，普通工单使用需求名称',async()=>{
  for(const [client,version,label] of [['青云','1.2.3','QY1230'],['海棠','3.4.0','HT340'],['变声器','1.2.3','bsq1230'],['demo','1.2.3','demo1230'],['','','优化登录']]){
    const chat=[{who:'我',text:client+version+' 优化登录'}]
    assert.equal(await suggest(row,chat,'','',async()=>({ticket:'1001',requirement:'优化登录',client,version})),'#1001 - '+label)
  }
})
test('禁止无依据的工单号和版本、无效标题',async()=>{
  for(const value of [{},{ticket:74,requirement:'其他需求'},{ticket:1001,version:'1.2.3',client:'青云'}])
    await assert.rejects(suggest(row,[],'','',async()=>value))
  for(const name of ['','  ','a\nb','a'.repeat(51)])assert.throws(()=>title(name))
})
test('Pi 追加原生标题，拒绝覆盖变化中的会话',t=>{
  const dir=fs.mkdtempSync(os.tmpdir()+'/rename-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const file=dir+'/test.jsonl'
  fs.writeFileSync(file,'{"type":"message","id":"abc"}')
  const p={file,time:fs.statSync(file).mtimeMs}
  renamePi(p,'#1001 - 优化登录',dir)
  const [original,event]=fs.readFileSync(file,'utf8').trim().split('\n').map(JSON.parse)
  assert.equal(event.parentId,original.id)
  assert.equal(event.name,'#1001 - 优化登录')
  assert.equal(event.type,'session_info')
  assert.throws(()=>renamePi({file,time:0},'other',dir))
})
