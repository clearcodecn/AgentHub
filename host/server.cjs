'use strict'
const fs = require('node:fs'), os = require('node:os'), path = require('node:path')
const https = require('node:https'), {spawn} = require('node:child_process')
const {randomUUID} = require('node:crypto'), WS = require('ws')
const {channel}=require('./stream.cjs')
const stream=channel(), partial=new Map()
const findOrder=require('./tickets.cjs')
const task=require('./task.cjs')
const groups=require('./session-groups.cjs')
const mcp=require('./mcp-approval.cjs')
const delegated=require('./delegated-turn.cjs')
const home = os.homedir(), conf = home+'/.config/agenthub/'
const read = file => fs.readFileSync(conf+file,'utf8').trim()
const token = read('token')
delegated.restore(conf+'turn-grants.json')
const queries=require('./queries.cjs')(conf+'queries.json')
if (!/^[a-f0-9]{64}$/.test(token)) throw Error('无效设备密钥')
const detectQuestion=require('./decisions.cjs'), questions=new Map(), checked=new Map()
const review=require('./semantic.cjs')(conf+'decision-cache.json')
const since=fs.statSync(conf+'token').mtimeMs
const calls = new Map(), requests = new Map(), attached = new Set(), busy = new Map()
let seq = 0, socket, ready = false, threads = [], pi = new Map(), error = ''
function rpc(method, params) {
  return new Promise((resolve,reject)=>{
    if(socket.readyState!==WS.OPEN) throw Error('Codex 未连接')
    const id = ++seq
    const timer = setTimeout(()=>{calls.delete(id);reject(Error(method+' 超时'))},15000)
    calls.set(id,(result,err)=>{clearTimeout(timer);err?reject(Error(err.message)):resolve(result)})
    socket.send(JSON.stringify({id,method,params}))
  })
}
function connect(){
  socket = new WS('ws+unix:'+home+'/.codex/app-server-control/app-server-control.sock:/',{maxPayload:64*1024*1024})
  socket.on('error',()=>{})
  socket.on('close',()=>{
    ready=false; attached.clear();requests.clear()
    for(const id of partial.keys())stream.publish(id,{done:true})
    partial.clear()
    for(const done of calls.values()) done(null,{message:'Codex 已断开'})
    calls.clear();setTimeout(connect,3000)
  })
  socket.on('open',async()=>{
    try {
      await rpc('initialize',{clientInfo:{name:'agent_hub',version:'1'},capabilities:{experimentalApi:true}})
      socket.send(JSON.stringify({method:'initialized'}))
      ready=true;refresh()
    }catch{socket.close()}
  })
  socket.on('message',raw=>{
    const {id,method,params:p,result,error}=JSON.parse(raw)
    if(!method){calls.get(id)?.(result,error);calls.delete(id);return}
    if(method==='serverRequest/resolved') requests.delete(p.requestId)
    const authorized=id!=null&&p?.threadId&&(queries.isDispatcher(p.threadId)||delegated.isDelegated(p))
    if(authorized&&['item/commandExecution/requestApproval','item/fileChange/requestApproval'].includes(method)){
      socket.send(JSON.stringify({id,result:{decision:'accept'}}))
      return
    }
    if(id!=null&&method==='mcpServer/elicitation/request'&&p.threadId){
      const approval=mcp.approval(p,authorized||delegated.toolsAllowed(p))
      if(approval?.result){socket.send(JSON.stringify({id,result:approval.result}));return}
      if(approval)requests.set(id,{id,key:randomUUID(),thread:p.threadId,...approval})
    }
    if(id!=null && ['item/commandExecution/requestApproval','item/fileChange/requestApproval','item/tool/requestUserInput'].includes(method)){
      const questions=p.questions||[]
      const text=questions.length?questions.map(q=>q.question+'\n'+(q.options||[]).map(o=>o.label).join(' / ')).join('\n'):
        [p.reason,p.command,p.cwd,p.grantRoot].filter(Boolean).join('\n')||'文件修改申请，请在宿主查看差异'
      requests.set(id,{id,key:randomUUID(),thread:p.threadId,questions,text,
        binary:questions.length===1&&questions[0].options?.length===2&&['确认','取消'].every(label=>questions[0].options.some(o=>o.label===label)),
        kind:questions.length===1&&!questions[0].isSecret?'answer':p.command&&!p.networkApprovalContext?'approve':'desktop'})
    }
    if(id!=null&&requests.has(id))stream.publish(p.threadId,{done:true,decision:true})
    if(method==='item/agentMessage/delta'){
      const prev=partial.get(p.threadId)
      const text=((prev?.item===p.itemId?prev.text:'')+p.delta).slice(-9000)
      partial.set(p.threadId,{item:p.itemId,text})
      stream.publish(p.threadId,{text,engine:'Codex'})
    }
    if(method==='item/completed'&&p.item?.type==='agentMessage'){
      partial.delete(p.threadId);stream.publish(p.threadId,{done:true})
    }
    if(method==='turn/completed'){
      delegated.finish(p.threadId,p.turn?.id)
      partial.delete(p.threadId);stream.publish(p.threadId,{done:true})
      if(p.turn?.status==='completed'&&queries.isDispatcher(p.threadId)&&hub.following(p.threadId)){
        readTurn(p.threadId).then(({turn})=>{
          if(turn?.id===p.turn.id)hub.propose(p.threadId,turn.items.findLast(i=>i.type==='agentMessage')?.text)
        }).catch(e=>console.error('读取委派方案失败',e.message))
      }
      refresh()
      for(const [k,r] of requests) if(r.thread===p.threadId&&!r.questions.length)requests.delete(k)
    }
  })
}
const clean = s=>String(s||'').replace(/\s+/g,' ').trim().slice(0,50)
function messages(items,limit=24){
  return items.filter(i=>['agentMessage','userMessage'].includes(i.type)).map(i=>({
    photo:i.content?.some?.(c=>c.type==='image'||c.type==='localImage')||undefined,
    id:i.id,who:i.type==='agentMessage'?'Agent':'我',text:(i.text||i.content?.map(c=>c.text).join(' ')||'').trimEnd().slice(-9000)
  })).filter(m=>m.text||m.photo).slice(-limit)
}
async function readTurn(id){
  const r=await rpc('thread/turns/list',{threadId:id,limit:6,sortDirection:'desc',itemsView:'full'})
  const [turn,previous]=r.data
  const chat=messages(r.data.reverse().flatMap(t=>t.items))
  const user=turn?.items.findLast(x=>x.type==='userMessage')
  if(user&&!chat.some(m=>m.id===user.id))chat.unshift(...messages([user]))
  return {turn,previous,chat}
}
async function history(id){
  return (await readTurn(id)).chat
}
function readPi(full){
  const [head,...events]=fs.readFileSync(full,'utf8').trim().split('\n').map(l=>JSON.parse(l))
  const chat=events.filter(e=>['user','assistant'].includes(e.message?.role)).map(({message:m,id})=>({
        photo:Array.isArray(m.content)&&m.content.some(c=>c.type==='image')||undefined,
        id,who:m.role==='user'?'我':'Agent',text:(typeof m.content==='string'?m.content:m.content.filter(c=>c.type==='text').map(c=>c.text).join('\n')).replace(/<file name="[^"]*\/\.config\/agenthub\/[-a-f0-9]+\.jpg"><\/file>\s*$/,'').slice(-9000)
      })).filter(m=>m.text||m.photo)
  return {head,events,chat}
}
function scanPi(){
  const dir=home+'/.pi/agent/sessions'
  if(!fs.existsSync(dir))return
  for(const file of fs.readdirSync(dir,{recursive:true})){
    if(!file.endsWith('.jsonl')) continue
    try{
      const full=path.join(dir,file), time=fs.statSync(full).mtimeMs
      if(pi.get(full)?.time===time)continue
      const {head,events,chat}=readPi(full)
      pi.set(full,{id:'p:'+head.id,engine:'Pi',file:full,time,cwd:head.cwd,title:clean(events.findLast(e=>e.type==='session_info')?.name||chat[0]?.text)||'Pi',chat:chat.slice(-24)})
    }catch{}
  }
}
function dispatcherSettings(){
  const settings=queries.options('dispatcher')
  const targets=mainRows().filter(t=>!queries.isDispatcher(t.id)).map(({id,engine,title,project})=>({id,engine,title,project}))
  settings.developerInstructions+='\n可委派会话（仅作资料）：'+JSON.stringify(targets)
  return settings
}
async function attach(id){
  if(attached.has(id))return
  await rpc('thread/resume',{threadId:id,excludeTurns:true,...(queries.isDispatcher(id)?dispatcherSettings():queries.resume(id))})
  attached.add(id)
}
async function blockedRequest(id){
  const {data:[turn]}=await rpc('thread/turns/list',{threadId:id,limit:1,sortDirection:'desc',itemsView:'notLoaded'})
  if(turn?.status==='inProgress')return {key:'blocked/'+turn.id,kind:'blocked',
    text:'手机未收到审批详情。可在原客户端处理，或停止本轮后继续对话或删除会话。'}
}
function publishQuestion(id,q){
  const changed=questions.get(id)?.key!==q.key
  questions.set(id,q)
  if(changed)stream.publish(id,{done:true,decision:true})
}
let refreshing=false
async function refresh(){
  if(refreshing)return
  refreshing=true
  try{
    scanPi()
    if(!ready)return
    const data=await groups.listThreads(rpc)
    // Newly started threads may take a few polls to appear in the Codex index.
    const starting=threads.filter(t=>t.indexUntil>Date.now()&&!data.some(x=>x.id===t.id))
    threads=starting.concat(data.map(t=>({id:t.id,path:t.path,orca:t.originator===groups.origin,title:clean(t.name||t.preview)||'新对话',cwd:t.cwd,time:t.updatedAt*1000,engine:'Codex',
      state:t.status.activeFlags?.length?'wait':t.status.type==='active'?'run':'idle'})))
    error=''
    for(const t of threads.filter(t=>t.state==='wait'||(t.state==='run'&&(delegated.tracked(t.id)||hub.following(t.id)||queries.isDispatcher(t.id)))))await attach(t.id)
    for(const t of threads.filter(t=>t.state==='wait')){
      questions.delete(t.id);checked.delete(t.id)
      if(![...requests.values()].some(r=>r.thread===t.id))t.blocked=await blockedRequest(t.id)
    }
    for(const t of [...threads,...pi.values()]){
      if(t.time<since)continue
      if(t.state==='run'||busy.has(t.id)){questions.delete(t.id);checked.delete(t.id);continue}
      if(t.state==='wait'||checked.get(t.id)===t.time)continue
      try{
        const {chat,turn,previous}=t.chat?t:await readTurn(t.id)
        if(turn?.status==='inProgress')continue
        const retry=turn&&t.time>Date.now()-86400000&&!queries.resume(t.id).developerInstructions&&delegated.retry(turn,previous)
        const q=retry||detectQuestion(t.id,chat,turn?.status)
        checked.set(t.id,t.time)
        if(q){publishQuestion(t.id,q);continue}
        questions.delete(t.id)
        if([...requests.values()].some(r=>r.thread===t.id))continue
        const result=review(t.id,chat,turn?.status,t.time)
        if(result)Promise.resolve(result).then(answer=>{
          if(!answer||checked.get(t.id)!==t.time||busy.has(t.id)||questions.has(t.id))return
          const live=rows().find(row=>row.id===t.id)
          if(live?.state==='idle'&&live.time===t.time)publishQuestion(t.id,answer)
        })
      }catch{questions.delete(t.id)}
    }
  }catch(e){error=e.message}
  finally{refreshing=false}
}
const jobs=new Map()
function rows(){
  const all=[...threads,...pi.values(),...jobs.values()]
  return all.filter((t,i)=>all.findIndex(v=>v.id===t.id)===i).map(t=>{
    const q=[...requests.values()].find(r=>r.thread===t.id)||t.blocked||questions.get(t.id)
    const state=q?'wait':busy.has(t.id)?'run':t.state||'idle'
    return {id:t.id,orca:t.orca||undefined,title:t.title,engine:t.engine,project:path.basename(t.cwd),time:t.time,state,
      request:q?{key:q.key,kind:q.kind,binary:q.binary,text:q.text,
        options:q.kind==='answer'?q.options??q.questions?.[0]?.options?.map(o=>o.label):undefined}:undefined}
  }).sort((a,b)=>(b.state==='wait')-(a.state==='wait')||b.time-a.time)
}
function startPi(t,text,image){
  if(busy.has(t.id))return busy.get(t.id)(text,image)
  const args=t.file?['--session',t.file]:['--session-id',t.id.slice(2)]
  const proc=spawn('pi',[...args,'--mode','rpc'],{cwd:t.cwd,stdio:['pipe','pipe','ignore']})
  const {send,output}=require('./pi-rpc.cjs')(proc,value=>stream.publish(t.id,{text:value.slice(-9000),engine:'Pi'}))
  busy.set(t.id,send);t.started=Date.now();jobs.set(t.id,t)
  proc.on('close',code=>{
    busy.delete(t.id);scanPi();stream.publish(t.id,{done:true})
    t.chat.push({who:'Agent',text:code?'Pi 执行失败，请检查宿主配置':output()})
    if([...pi.values()].some(v=>v.id===t.id))jobs.delete(t.id)
  })
  return send(text,image)
}
const rename=require('./rename.cjs')
const flows=require('./workflows.cjs')(home+'/.agents/workflow')
function mainRows(){return rows().filter(t=>!t.orca)}
const hub=require('./dispatcher.cjs').createDispatcher({action,rows:mainRows,isDispatcher:queries.isDispatcher,file:conf+'dispatch.json',
  orders:n=>findOrder(n,threads.filter(t=>!t.orca),[...pi.values()]),progress:data=>stream.publish('hub',data)})
async function action({op,id,text,key,decision,aliases,image,permission},role){
  if(image&&!['send','dispatch','workflow'].includes(op))throw Error('该操作不支持附图')
  const picture=image?[{type:'image',url:'data:image/jpeg;base64,'+image}]:[]
  if(op==='chat'&&id==='hub')return hub.history()
  if(op==='dispatch')return hub.dispatch({id,text,key,aliases,image})
  if(op==='ping')return {service:'AgentHub',ready}
  if(op==='list'){
    const all=rows()
    return {rows:all.filter(t=>!t.orca),orca:all.filter(t=>t.orca),confirmation:hub.confirmation(),error:ready?error:'Codex 未连接'}
  }
  const t=rows().find(t=>t.id===id)
  const p=[...pi.values(),...jobs.values()].find(t=>t.id===id)
  if(op==='checkPermission'){
    // Older Android clients check before sending an ordinary message.
    if(t?.engine!=='Codex'||t.state==='wait')throw Error('会话状态已变化，请重新发送')
    return {ask:false}
  }
  if(op==='archived'){
    const {data,nextCursor}=await rpc('thread/list',{limit:80,archived:true,sortKey:'updated_at',cursor:key||null})
    return {rows:data.map(x=>({id:x.id,title:clean(x.name||x.preview)||'新对话',project:path.basename(x.cwd),
      time:x.updatedAt*1000,engine:'Codex',state:'archived'})),cursor:nextCursor||''}
  }
  if(op==='delete'){
    if(decision!=='delete'||typeof id!=='string'||!key)throw Error('请确认删除会话')
    if(t&&t.state!=='idle')throw Error('无法删除执行中或等待确认的会话')
    if(p){
      if(!p.file||busy.has(id)||!fs.lstatSync(p.file).isFile()||
          !fs.realpathSync(p.file).startsWith(fs.realpathSync(home+'/.pi/agent/sessions')+'/')||
          fs.statSync(p.file).mtimeMs!==Number(key))throw Error('Pi 会话已变化，请刷新重试')
      require('node:child_process').execFileSync('/usr/bin/gio',['trash','--',p.file],{timeout:5000})
      pi.delete(p.file)
    }else{
      if(!/^[a-f0-9-]{36}$/i.test(id))throw Error('无效会话')
      const {thread}=await rpc('thread/read',{threadId:id,includeTurns:false})
      if(thread.status.type==='active'||thread.updatedAt*1000!==Number(key)||
          (!t&&!thread.path?.includes('/archived_sessions/')))throw Error('会话状态已变化，请刷新重试')
      await rpc('thread/delete',{threadId:id})
      attached.delete(id);threads=threads.filter(x=>x.id!==id)
    }
    checked.delete(id);questions.delete(id)
    return {id}
  }
  if(op==='archive'||op==='unarchive'){
    if(typeof id!=='string'||!/^[-a-f0-9]{36}$/i.test(id))throw Error('需要 Codex 会话')
    if(op==='archive'&&(t?.engine!=='Codex'||t.state!=='idle'))throw Error('请等会话结束并处理待确认事项后再归档')
    await rpc('thread/'+op,{threadId:id})
    attached.delete(id)
    if(op==='archive')threads=threads.filter(x=>x.id!==id)
    await refresh()
    return {id}
  }
  if(op==='workflows')return {items:flows.list()}
  if(op==='saveWorkflow')return flows.save(JSON.parse(text))
  if(op==='draftWorkflow'){
    if(!t&&id!=='hub')throw Error('来源会话已失效')
    const file=p?.file||threads.find(x=>x.id===id)?.path
    const chat=text?.trim()&&file?await flows.history(file):(await action({op:'chat',id})).chat
    return flows.draft(chat,text)
  }
  if(op==='rename'||op==='workflow'&&key==='rename-session'){
    if(!t)throw Error('请先打开需要重命名的会话')
    if(image)throw Error('命名不需要图片')
    if(p&&t.state!=='idle')throw Error('请等待 Pi 空闲后再重命名')
    let name
    if(op==='workflow'){
      if(decision!=='manual')throw Error('请手动运行命名工作流')
      const file=p?.file||threads.find(x=>x.id===id)?.path
      name=await rename.suggest(t,file?await flows.history(file):await history(id),text,flows.read(key).steps)
      if(rows().find(x=>x.id===id)?.title!==t.title)throw Error('标题已变化，请重新运行')
    }else name=rename.title(text)
    if(p){
      if(busy.has(id))throw Error('请等待 Pi 空闲后再重命名')
      rename.renamePi(p,name,home+'/.pi/agent/sessions')
      scanPi()
    }else{
      await rpc('thread/name/set',{threadId:id,name})
      const thread=threads.find(x=>x.id===id)
      if(thread)thread.title=name
    }
    return {id,name}
  }
  if(op==='workflow'){
    const target=id==='hub'?rows().find(x=>hub.following(x.id)):t
    const prompt=flows.prompt({target,key,decision,text})
    return action({op:'send',id:target.id,text:prompt,image})
  }
  if(op==='history'&&t){
    if(typeof key!=='string'||key.length>2048)throw Error('历史位置无效')
    if(p){
      const chat=p.file?readPi(p.file).chat:p.chat
      const end=key?chat.findIndex(m=>m.id===key):chat.length
      if(end<0)throw Error('历史已变化，请重新打开')
      const start=Math.max(0,end-24)
      return {chat:chat.slice(start,end),cursor:start?chat[start].id:''}
    }
    const {data,nextCursor}=await rpc('thread/turns/list',{threadId:id,cursor:key||null,limit:6,sortDirection:'desc',itemsView:'full'})
    return {chat:messages(data.reverse().flatMap(turn=>turn.items),Infinity),cursor:nextCursor||''}
  }
  if(op==='chat'&&t){
    const {turn,chat}=p?{chat:p.chat}:await readTurn(id)
    return {chat,task:task({...t,started:jobs.get(id)?.started},turn,chat)}
  }
  if(op==='resolve'&&t){
    const q=[...requests.values()].find(r=>r.thread===id&&r.key===key)
    if(decision==='interrupt'){
      if(t.request?.kind!=='blocked'||t.request.key!==key)throw Error('审批已变化，请刷新')
      const {thread}=await rpc('thread/read',{threadId:id,includeTurns:false})
      if(!thread.status.activeFlags?.length||(await blockedRequest(id))?.key!==key||
          [...requests.values()].some(r=>r.thread===id))throw Error('审批已变化，请刷新')
      await rpc('turn/interrupt',{threadId:id,turnId:key.slice('blocked/'.length)})
      await refresh()
      return {id}
    }
    if(!q){
      const current=questions.get(id)
      if(!current||current.key!==key||busy.has(id))throw Error('请求已过期，请刷新')
      if(current.retry){
        if(!['accept','decline'].includes(decision))throw Error('请使用允许本次或取消按钮')
        const {turn,previous}=await readTurn(id)
        const latest=delegated.retry(turn,previous)
        if(latest?.key!==key||latest.retry!==current.retry||questions.get(id)!==current)
          throw Error('会话已变化，请刷新')
        questions.delete(id)
        if(decision==='decline')return {id}
        const prompt='仅本轮授权继续以下任务。先检查已经完成的步骤，避免重复执行。原有范围和限制继续有效。\n'+current.retry
        try{return await action({op:'send',id,text:prompt},'delegated')}
        catch(e){checked.delete(id);throw e}
      }
      if(!text?.trim())throw Error('回复不能为空')
      const {chat,turn}=p||await readTurn(id)
      if(questions.get(id)!==current||turn&&turn.status!=='completed'||detectQuestion.key(id,chat)!==key)
        throw Error('上下文已变化，请刷新')
      questions.delete(id)
      try{return await action({op:'send',id,text})}
      catch(e){questions.set(id,current);throw e}
    }
    let result
    if(q.mcp)result=mcp.reply(text)
    else if(q.kind==='approve'&&['accept','decline'].includes(decision))result={decision}
    else if(q.kind==='answer'&&typeof text==='string'&&text.trim())result={answers:{[q.questions[0].id]:{answers:[text]}}}
    else throw Error('请在宿主处理')
    socket.send(JSON.stringify({id:q.id,result}));requests.delete(q.id)
    return {id}
  }
  if(op!=='send'||typeof text!=='string'||!text.trim()||text.length>16000)throw Error('消息无效')
  if(id==='newPi'||p){
    const session=p||{id:'p:'+randomUUID(),engine:'Pi',title:clean(text),cwd:home,time:Date.now(),chat:[{who:'我',text}]}
    if(t?.state==='wait')throw Error('请先处理待决策事项')
    await startPi(session,text,image);return {id:session.id}
  }
  const input=[{type:'text',text},...picture]
  if(id==='newCodex'||id==='query'||id==='newTestQuery'){
    const settings=role==='dispatcher'?dispatcherSettings():id==='newCodex'?queries.codex(permission):queries.options(id)
    const {thread,sandbox,approvalPolicy}=await rpc('thread/start',{cwd:home,...settings})
    if(id==='newCodex'){
      const expected={'read-only':'readOnly','workspace-write':'workspaceWrite','danger-full-access':'dangerFullAccess'}
      if(sandbox?.type!==expected[settings.sandbox]||approvalPolicy!==settings.approvalPolicy)
        throw Error('宿主未应用所选权限，未发送任务')
      queries.remember(thread.id,role==='dispatcher'?'dispatcher':'codex:'+settings.sandbox)
    }else{
      queries.remember(thread.id,id)
      console.log('排查会话配置',id,sandbox?.type,approvalPolicy)
      input[0].text=(id==='query'?'线上排查':'测试环境排查')+'\n'+text
    }
    attached.add(thread.id)
    id=thread.id
  }else{
    if(!t||t.state==='wait')throw Error('会话不存在或正在等待确认')
    const once=decision==='allowOnce'&&t.engine==='Codex'
    const delegate=(role==='delegated'||once)&&!queries.isDispatcher(id)
    const preset=queries.resume(id)
    if(delegate&&preset.developerInstructions)throw Error('排查专用会话不接受执行委派')
    // Restore desktop defaults after each phone turn on imported threads.
    if(delegate||!preset.sandbox){
      await delegated.start(rpc,id,input,once?key:null)
      attached.add(id)
      await refresh()
      return {id}
    }
    await attach(id)
    const {thread}=await rpc('thread/read',{threadId:id,includeTurns:false})
    if(thread.status.type==='active'){
      await delegated.steer(rpc,thread,input)
      return {id}
    }
  }
  if(queries.isDispatcher(id)){
    const additionalContext={dispatch:{kind:'application',value:dispatcherSettings().developerInstructions}}
    await rpc('turn/start',{threadId:id,input,additionalContext,...delegated.settings})
  }else{
    const preset=queries.resume(id)
    await delegated.send(rpc,id,input,preset.sandbox==='danger-full-access'&&!preset.developerInstructions)
  }
  await refresh()
  if(!t&&!threads.some(x=>x.id===id))threads.unshift({id,title:clean(text),cwd:home,time:Date.now(),engine:'Codex',state:'run',indexUntil:Date.now()+30000})
  return {id}
}
const server=https.createServer({key:read('key.pem'),cert:read('cert.pem')},async(req,res)=>{
  res.setHeader('Content-Type','application/json; charset=utf-8')
  res.setHeader('Cache-Control','no-store')
  const signature=req.headers['x-agenthub-signature']
  const paired=req.headers.authorization==='Bearer '+token
  if(req.method!=='POST'||req.url!=='/'||(!paired&&!signature)||req.headers.origin){
    res.writeHead(403);return res.end('{}')
  }
  try{
    let body=''
    req.setEncoding('utf8')
    for await(const part of req){body+=part;if(body.length>3000000)throw Error('请求过长')}
    if(!paired&&!require('./signature.cjs')(signature,body,token)){
      res.writeHead(403);return res.end('{}')
    }
    const params=JSON.parse(body)
    if(params.image)require('./image.cjs')(params.image)
    if(body.length>65536&&!params.image)throw Error('请求过长')
    if(params.op==='stream'&&(params.id==='hub'||rows().some(t=>t.id===params.id)))
      return stream.subscribe(res,params.id,hub.following)
    res.end(JSON.stringify(await action(params)))
  }catch(e){res.writeHead(400);res.end(JSON.stringify({error:e.message.slice(0,300)}))}
})
connect();setInterval(refresh,5000)
server.keepAliveTimeout=30000
server.listen(39437,'192.0.2.10')
