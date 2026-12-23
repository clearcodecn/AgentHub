'use strict'
// 'never' rejects MCP calls before the bridge receives their approval request.
const settings={sandboxPolicy:{type:'dangerFullAccess'},approvalPolicy:'on-request'}
const fs=require('node:fs')
let active=new Map(),tools=new Map(),file
function restore(path){
  file=path
  if(!fs.existsSync(file))return
  const saved=JSON.parse(fs.readFileSync(file,'utf8'))
  active=new Map(saved.active)
  tools=new Map(saved.tools)
}
function save(){
  if(!file)return
  try{
    fs.writeFileSync(file+'.tmp',JSON.stringify({active:[...active],tools:[...tools]}),{mode:0o600})
    fs.renameSync(file+'.tmp',file)
  }catch(e){console.error('保存本轮权限失败',e.code)}
}
function tracked(id){return active.has(id)||tools.has(id)}
function allowTools(threadId,turnId){
  if(turnId){tools.set(threadId,turnId);save()}
}
function toolsAllowed({threadId,turnId}){
  return !!turnId&&tools.get(threadId)===turnId
}
async function send(rpc,threadId,input,full=true){
  const params=full?settings:{approvalPolicy:'on-request'}
  const {turn}=await rpc('turn/start',{threadId,input,...params})
  if(full){active.set(threadId,turn.id);save()}
  else allowTools(threadId,turn.id)
}
async function steer(rpc,thread,input){
  if(thread.status.activeFlags?.length)throw Error('请先处理审批')
  const threadId=thread.id
  const {data:[turn]}=await rpc('thread/turns/list',{threadId,limit:1,sortDirection:'desc',itemsView:'notLoaded'})
  if(turn?.status!=='inProgress')throw Error('状态已变化，请刷新重试')
  await rpc('turn/steer',{threadId,expectedTurnId:turn.id,input})
  allowTools(threadId,turn.id)
}
async function start(rpc,threadId,input,expected=null){
  const {thread,sandbox,approvalPolicy}=await rpc('thread/resume',{threadId,excludeTurns:true})
  if(expected!==null&&(!expected||String(thread.updatedAt)!==expected))throw Error('会话已变化，请重新授权')
  if(thread.status.type==='active'){
    if(expected!==null)throw Error('会话已变化，请重新授权')
    return steer(rpc,thread,input)
  }
  await send(rpc,threadId,input)
  // turn/start also sets defaults. Reset subsequent turns without changing this one.
  await rpc('thread/settings/update',{threadId,sandboxPolicy:sandbox,approvalPolicy})
}
function retry(turn,previous){
  const denied=t=>t?.status==='completed'&&t.items.some(i=>i.type==='commandExecution'&&
    i.status==='failed'&&i.aggregatedOutput?.trim()==='Command denied by sandbox')&&
    /bwrap|沙箱/.test(t.items.findLast(i=>i.type==='agentMessage')?.text||'')
  if(!turn?.id||!denied(turn))return
  function instruction(t){
    const content=t.items.findLast(i=>i.type==='userMessage')?.content
    if(content?.length===1&&content[0].type==='text')return content[0].text.trim()
  }
  const consent=/^(?:允许授权|允许|同意|授权|确认|允许本次)[。！!]*$/
  let task=instruction(turn)
  if(consent.test(task)&&denied(previous))task=instruction(previous)
  if(!task||consent.test(task)||task.length>2000)return
  return {kind:'approve',key:'sandbox/'+turn.id,retry:task,
    text:'沙箱阻止了命令。是否仅本轮以完整本机权限继续？本轮命令和 MCP 读写不再逐项询问。\n任务：'+task}
}
function isDelegated({threadId,turnId}){
  return !!turnId&&active.get(threadId)===turnId
}
function finish(id,turnId){
  if(!turnId||tools.get(id)!==turnId&&active.get(id)!==turnId)return
  if(tools.get(id)===turnId)tools.delete(id)
  if(active.get(id)===turnId)active.delete(id)
  save()
}
module.exports={restore,tracked,settings,start,steer,send,toolsAllowed,retry,isDelegated,finish}
