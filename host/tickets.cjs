'use strict'
const {promisify}=require('node:util')
const grep=promisify(require('node:child_process').execFile)
const fs=require('node:fs/promises')
const path=require('node:path')
const root=path.join(require('node:os').homedir(),'.codex','sessions')+path.sep
async function findOrder(number,threads,pi){
  if(!/^\d{1,10}$/.test(number))return []
  const strong=new RegExp('(?:绑定(?:了)?(?:\\s*DTP)?\\s*工单|DTP\\s*工单)[ #：:*]*'+number+'(?!\\d)','i')
  const found=pi.filter(t=>t.chat.some(m=>strong.test(m.text))).map(t=>t.id)
  const files=threads.filter(t=>t.path?.startsWith(root)&&t.path.endsWith(t.id+'.jsonl'))
  if(!files.length)return found
  let names
  try{
    const {stdout}=await grep('/usr/bin/grep',['-lF','--',number,...files.map(t=>t.path)],{timeout:6000,env:{LC_ALL:'C'}})
    names=new Set(stdout.trim().split('\n'))
  }catch(e){if(e.code===1)return found;throw Error('工单历史检索未完成，请手动选择会话')}
  for(const t of files.filter(t=>names.has(t.path))){
    const f=await fs.open(t.path,'r')
    try{
      for await(const line of f.readLines()){
        if(!line.includes(number))continue
        let p
        try{p=JSON.parse(line).payload}catch{continue}
        if(p?.type==='message'&&['user','assistant'].includes(p.role)&&Array.isArray(p.content)
           &&p.content.some(c=>strong.test(c.text||''))){found.push(t.id);break}
      }
    }finally{await f.close()}
  }
  return found
}
module.exports=findOrder
