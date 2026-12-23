const test=require('node:test'),assert=require('node:assert/strict')
const fs=require('node:fs'),os=require('node:os')
const {createDispatcher}=require('./dispatcher.cjs')
const rows=()=>[{id:'a',title:'开发工单',engine:'Codex',project:'商城',state:'idle'},
  {id:'b',title:'开发工单',engine:'Pi',project:'商城',state:'idle'}]
function setup(t,model,sessions=rows){
  const dir=fs.mkdtempSync(os.tmpdir()+'/dispatch-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const sent=[],action=async ({op,id,text})=>{
    if(op==='send')sent.push({id,text})
    if(id==='newCodex')return {id:'lookup-session'}
    return {chat:[{who:'我',text:id==='a'?'支付回调重试':'商品搜索和索引优化'},
      ...sent.filter(x=>x.id===id).flatMap(x=>[{who:'我',text:x.text},{who:'Agent',text:'OK'}])]}
  }
  return {...createDispatcher({rows:sessions,action,file:dir+'/log',model}),sent}
}
test('选择目标、跟进原会话、只展示一次回复',async t=>{
  const h=setup(t,async input=>{
    assert.equal(input.sessions[1].topic[0],'商品搜索和索引优化')
    return {mode:'delegate',targets:[2],confidence:0.95,text:'搜索'}
  })
  await h.dispatch({text:'继续优化索引'})
  assert.deepEqual(h.sent,[])
  await h.dispatch({id:'b',key:h.confirmation().key})
  assert.deepEqual(h.sent,[{id:'b',text:'继续优化索引'}])
  for(let i=0;i<2;i++)assert.deepEqual((await h.history()).chat.map(x=>x.who),['我','调度','Pi'])
})
test('不确定、敏感操作和无效会话不自动发送，选择不可重放',async t=>{
  const h=setup(t,async({task})=>({mode:'delegate',targets:task==='无效'?[9]:[1],confidence:task==='继续'?0.5:1,text:'选择'}))
  await assert.rejects(h.dispatch({text:'无效'}))
  await h.dispatch({text:'上线'})
  assert.equal(h.sent.length,0)
  await h.dispatch({text:'继续'})
  const key=(await h.history()).chat.at(-1).key
  assert.ok(key)
  await assert.rejects(h.dispatch({id:'b',key}))
  await h.dispatch({id:'a',key})
  await assert.rejects(h.dispatch({id:'a',key}))
  assert.deepEqual(h.sent,[{id:'a',text:'继续'}])
  const result=(await h.history()).chat
  assert.ok(result.findLast(x=>x.who==='调度').target==='a')
  assert.equal(result.at(-3).who,'我')
})
test('用真实调度模型区分同名会话，仅模拟转交', {skip:!process.env.LIVE},async t=>{
  const h=setup(t)
  await h.dispatch({text:'请继续优化商品搜索的索引策略，给我一版建议。'})
  await h.dispatch({id:'b',key:h.confirmation().key})
  assert.equal(h.sent[0]?.id,'b')
  await h.dispatch({text:'再给两条建议'})
  await h.dispatch({id:'b',key:h.confirmation().key})
  assert.equal(h.sent[1]?.id,'b')
  await h.dispatch({text:'换到支付那边，帮我分析一下回调失败的原因。'})
  await h.dispatch({id:'a',key:h.confirmation().key})
  assert.equal(h.sent[2]?.id,'a')
})
test('工单链接唯一命中，授权后转交给模拟会话',async t=>{
  const dir=fs.mkdtempSync(os.tmpdir()+'/ticket-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const h=createDispatcher({rows, file:dir+'/log',orders:async n=>{assert.equal(n,'1001');return ['a']},
    action:async p=>{assert.equal(p.id,'a');return {chat:[]}},model:async()=>assert.fail('无需模型')})
  await h.dispatch({text:'https://tickets.example.invalid/#/layout/orderDetailV2/1001\n部署到测试环境'})
  assert.ok(!h.following('a'))
  await h.dispatch({id:'a',key:h.confirmation().key})
  assert.ok(h.following('a'))
})
test('流式回复按会话隔离，结束后不重放',()=>{
  const {channel}=require('./stream.cjs'),bus=channel()
  const res=new (require('node:events').EventEmitter)(),frames=[]
  res.writeHead=()=>{}
  res.write=line=>frames.push(JSON.parse(line))
  bus.subscribe(res,'a',()=>false)
  try{
    bus.publish('b',{text:'其他项目'})
    bus.publish('a',{text:'先'})
    bus.publish('a',{text:'先检查'})
    bus.publish('a',{done:true})
    assert.deepEqual(frames.map(x=>x.text),[undefined,'先','先检查',undefined])
  }finally{res.emit('close')}
  bus.subscribe(res,'a',()=>false)
  res.emit('close')
  assert.deepEqual(frames.at(-1),{})
})
test('恢复旧调度记录并跟进确认后的发布进展',async t=>{
  const dir=fs.mkdtempSync(os.tmpdir()+'/follow-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const file=dir+'/log'
  fs.writeFileSync(file,JSON.stringify([{who:'我',text:'发布请求'},{who:'调度',text:'请选会话'},
    {who:'调度',target:'a',text:'已委派',reply:{who:'Codex',text:'等待确认'}}]))
  const chat=[{who:'我',text:'历史任务'},{who:'我',text:'发布请求'},{who:'Agent',text:'等待确认'},
    {who:'我',text:'确认'},{who:'Agent',text:'正在发布'}]
  const h=createDispatcher({file,rows,action:async()=>({chat,task:{state:'run'}})})
  assert.ok(h.following('a'))
  const result=await h.history()
  assert.equal(result.task.state,'run')
  assert.deepEqual(result.chat.slice(3).map(x=>x.text),['等待确认','确认','正在发布'])
  chat.push({who:'Agent',text:'已发布'})
  assert.equal((await h.history()).chat.at(-1).text,'已发布')
})
test('运行阶段取自真实执行项，失败和审批优先展示',()=>{
  const task=require('./task.cjs')
  const turn={status:'inProgress',startedAt:123,items:[{type:'agentMessage',text:'构建完成'},{type:'mcpToolCall'}]}
  const result=task({state:'run'},turn,[])
  assert.equal(result.label,'调用服务')
  assert.equal(result.detail,'构建完成')
  assert.deepEqual(result.steps,['调用服务'])
  assert.deepEqual(task({state:'idle'},{items:[{type:'commandExecution',command:'hidden',exitCode:1,status:'completed'}]},[]).steps,['执行命令 · 未通过'])
  assert.equal(result.started,123000)
  assert.equal(task({state:'wait'},turn,[]).label,'等待确认')
  assert.equal(task({state:'idle'},{...turn,status:'failed'},[]).state,'error')
})
test('另一个项目待选择时，之前委派的会话仍能同步追加消息',async t=>{
  const dir=fs.mkdtempSync(os.tmpdir()+'/parallel-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const file=dir+'/log'
  fs.writeFileSync(file,JSON.stringify([{who:'我',text:'项目 A'},{who:'调度',target:'a',reply:{who:'Codex',text:'请确认'}},
    {who:'我',text:'项目 B'},{who:'调度',options:['b'],key:'k'}]))
  const chat=[{who:'我',text:'项目 A'},{who:'Agent',text:'请确认'},{who:'我',text:'确认'},{who:'Agent',text:'执行中'}]
  const h=createDispatcher({file,rows,action:async()=>({chat,task:{state:'run'}})})
  const result=await h.history()
  assert.equal(result.task.state,'wait')
  assert.deepEqual(result.chat.map(m=>m.text).slice(2,6),['请确认','确认','执行中','项目 B'])
})
test('取消委派不发送到目标，确认令牌随即失效',async t=>{
  const h=setup(t,async()=>({mode:'choose',targets:[1],text:'选择'}))
  await h.dispatch({text:'整理发布流程'})
  const {task}=await h.history()
  assert.equal(task.candidate,'a')
  assert.equal(h.confirmation().key,task.key)
  await h.dispatch({id:'dismiss',key:task.key})
  assert.equal(h.confirmation(),undefined)
  assert.equal((await h.history()).task,undefined)
  await assert.rejects(h.dispatch({id:'a',key:task.key}))
  assert.deepEqual(h.sent,[])
})
test('工作流保存、发现、执行、拒绝重复和非法路径',async t=>{
  const dir=fs.mkdtempSync(os.tmpdir()+'/flows-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const flows=require('./workflows.cjs')(dir)
  const data={name:'会话复盘',description:'生成交接摘要',steps:'提取结论\n核查进度'}
  flows.save(data)
  const [{key}]=flows.list()
  assert.deepEqual(flows.read(key),data)
  assert.throws(()=>flows.save(data))
  assert.throws(()=>flows.read('../other'))
  assert.throws(()=>flows.save({...data,name:'bad\n---'}))
  fs.symlinkSync(dir+'/'+key,dir+'/alias')
  assert.equal(flows.list().length,1)
  assert.throws(()=>flows.save({...data,name:'标题超过四字'}))
  assert.equal(flows.list()[0].steps,data.steps)
  const opts={target:rows()[0],key,decision:'manual',text:'本次测试'}
  const prompt=flows.prompt(opts)
  assert.ok(prompt.includes(data.steps)&&prompt.endsWith('\n本次测试'))
  assert.throws(()=>flows.prompt({...opts,target:null}),/打开/)
  assert.throws(()=>flows.prompt({...opts,decision:''}),/手动/)
  assert.throws(()=>flows.prompt({...opts,target:{state:'wait'}}),/等待确认/)
  const h=createDispatcher({rows:()=>[],file:dir+'/log',
    action:async()=>assert.fail('禁止自动执行'),
    model:async()=>({mode:'workflow',workflow:key,confidence:0.98,text:'复盘',targets:[]})})
  await h.dispatch({text:'运行会话复盘'})
  assert.match((await h.history()).chat.at(-1).text,/手动运行/)
})
test('多轮只读取当前会话，明确切换才检索历史',async t=>{
  const reads=[],sent=[],sizes=[]
  const dir=fs.mkdtempSync(os.tmpdir()+'/continue-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const h=createDispatcher({rows,file:dir+'/log',action:async p=>{
    ;(p.op==='chat'?reads:sent).push(p.id)
    return {chat:[]}
  },model:async ({sessions,task})=>{
    sizes.push(sessions.length)
    if(sessions.length===1)return {mode:task==='切到支付'?'search':'continue'}
    return {mode:'delegate',confidence:1,targets:[task==='切到支付'?1:2],text:'已匹配'}
  }})
  await h.dispatch({text:'分析商品索引'})
  await h.dispatch({id:'b',key:h.confirmation().key})
  reads.length=0
  for(const text of ['继续','补上测试']){await h.dispatch({text});await h.dispatch({id:'b',key:h.confirmation().key})}
  assert.ok(reads.every(id=>id==='b'))
  await h.dispatch({text:'切到支付'})
  await h.dispatch({id:'a',key:h.confirmation().key})
  assert.deepEqual(sent,['b','b','b','a'])
  assert.deepEqual(sizes,[2,1,1,1,2])
})
test('多条工单绑定只列候选，不沿用上一目标',async t=>{
  const dir=fs.mkdtempSync(os.tmpdir()+'/tickets-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const h=createDispatcher({rows,file:dir+'/log',orders:async n=>n==='100'?['a']:['a','b'],
    action:async p=>{if(p.op==='send')assert.equal(p.text,'查看工单100');return {chat:[]}},
    model:async()=>assert.fail('已精确匹配')})
  await h.dispatch({text:'查看工单100'})
  await h.dispatch({id:'a',key:h.confirmation().key})
  await h.dispatch({text:'查看工单101'})
  assert.deepEqual((await h.history()).chat.at(-1).options,['a','b'])
})
test('图片等待候选选择后原样交付，不写入调度历史',async t=>{
  const dir=fs.mkdtempSync(os.tmpdir()+'/attachment-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const file=dir+'/log',sent=[]
  const h=createDispatcher({rows,file,action:async p=>{
    if(p.op==='send')sent.push(p)
    return {chat:[]}
  },model:async()=>({mode:'choose',targets:[1,2],text:'选择'})})
  await h.dispatch({text:'识别截图',image:'private-attachment'})
  const key=(await h.history()).task.key
  assert.equal(sent.length,0)
  assert.ok(!fs.readFileSync(file,'utf8').includes('private-attachment'))
  await h.dispatch({key,id:'b'})
  assert.equal(sent[0].image,'private-attachment')
  assert.ok(!fs.readFileSync(file,'utf8').includes('private-attachment'))
  assert.throws(()=>require('./image.cjs')('/9j/broken'))
})

test('跨版本禅道查询自动交给 Codex，保留上下文，支持读写',async t=>{
  const h=setup(t,async({task})=>({mode:task==='查我的 Bug'?'reply':'lookup',targets:[],text:''}))
  await h.dispatch({text:'查我的 Bug'})
  await h.dispatch({text:'用 MCP 修改禅道指派人'})
  await h.dispatch({text:'用禅道 MCP 按版本分流'})
  assert.equal(h.sent.length,2)
  assert.match(h.sent[0].text,/修改禅道指派人/)
  assert.equal(h.sent[0].id,'newCodex')
  assert.match(h.sent[1].text,/查我的 Bug.*用禅道 MCP 按版本分流/)
  assert.equal((await h.history()).chat.at(-1).target,'lookup-session')
})
test('真实模型识别禅道跨版本分诊，仅模拟交付',{skip:!process.env.LIVE},async t=>{
  const h=setup(t)
  await h.dispatch({text:'关注一下禅道指派给我的bug 并且分配给各个版本对应的对话去处理'})
  assert.equal(h.sent[0]?.id,'newCodex')
})

test('不同任务一次授权，不能重放或部分误发',async t=>{
  const h=setup(t,async()=>({mode:'batch',targets:[1,2],tasks:['修 A','修 B'],text:''}))
  await h.dispatch({text:'分别修复'})
  const {key,batch,preview}=h.confirmation()
  assert.equal(batch,2)
  assert.match(preview,/修 A/)
  assert.equal((await h.history()).task.batch,2)
  await assert.rejects(h.dispatch({id:'a',key}))
  assert.deepEqual(h.sent,[])
  await h.dispatch({id:'batch',key})
  assert.deepEqual(h.sent,[{id:'a',text:'修 A'},{id:'b',text:'修 B'}])
  await assert.rejects(h.dispatch({id:'batch',key}))
})
test('仅调度会话可提交委派方案，拒绝未知目标，取消不发送',async t=>{
  const dir=fs.mkdtempSync(os.tmpdir()+'/proposal-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const file=dir+'/log'
  fs.writeFileSync(file,JSON.stringify([{who:'调度',target:'main'}]))
  const h=createDispatcher({file,rows,isDispatcher:id=>id==='main',action:()=>assert.fail()})
  const plan='AGENTHUB_TASKS=[{"id":"a","text":"修 A"},{"id":"b","text":"修 B"}]'
  h.propose('a',plan)
  assert.equal(h.confirmation(),undefined)
  h.propose('main',plan)
  assert.equal(h.confirmation().batch,2)
  await h.dispatch({id:'dismiss',key:h.confirmation().key})
  assert.equal(h.confirmation(),undefined)
})
test('批量授权后单个目标阻塞不影响其他会话，结果独立且旧授权失效',async t=>{
  const dir=fs.mkdtempSync(os.tmpdir()+'/partial-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const list=rows(),sent=[]
  const h=createDispatcher({file:dir+'/log',rows:()=>list,
    model:async()=>({mode:'batch',targets:[1,2],tasks:['修 A','修 B'],text:''}),
    action:async p=>{if(p.op==='send')sent.push(p.id);return {chat:[]}}})
  await h.dispatch({text:'分别修复'})
  const {key}=h.confirmation()
  list[0].state='wait'
  list[1].state='run'
  await h.dispatch({id:'batch',key})
  assert.deepEqual(sent,['b'])
  const result=(await h.history()).chat
  assert.ok(result.some(m=>m.text.includes('委派未确认')))
  assert.equal(result.at(-1).target,'b')
  await assert.rejects(h.dispatch({id:'batch',key}))
})
test('MCP 写请求由调度执行且不授权其他会话',async t=>{
  const dir=fs.mkdtempSync(os.tmpdir()+'/mcp-dispatch-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const calls=[]
  const h=createDispatcher({file:dir+'/log',rows,
    model:async()=>({mode:'lookup',targets:[],text:''}),
    action:async (p,dispatcher)=>{if(p.op==='send')calls.push([p.id,dispatcher]);return {chat:[],id:'main'}}})
  await h.dispatch({text:'使用禅道 MCP 更新 Bug 备注'})
  assert.deepEqual(calls,[['newCodex','dispatcher']])
  assert.equal(h.confirmation(),undefined)
})
test('已授权委派只为本轮开通本地执行和MCP 读写，恢复后续权限',async()=>{
  const d=require('./delegated-turn.cjs'),calls=[]
  const initial={thread:{status:{type:'idle'}},sandbox:{type:'workspaceWrite'},approvalPolicy:'never'}
  const rpc=async(m,p)=>{
    calls.push([m,p])
    return m==='thread/resume'?initial:{turn:{id:'one'}}
  }
  await d.start(rpc,'a',[])
  assert.equal(calls[1][1].sandboxPolicy.type,'dangerFullAccess')
  assert.equal(calls[1][1].approvalPolicy,'on-request')
  assert.deepEqual(calls[2],['thread/settings/update',{threadId:'a',sandboxPolicy:initial.sandbox,approvalPolicy:'never'}])
  const p={threadId:'a',turnId:'one',serverName:'zentao',_meta:{tool_name:'get_bug'}}
  assert.ok(d.isDelegated(p))
  assert.ok(d.isDelegated({...p,serverName:'dtp',_meta:{tool_name:'order.steps'}}))
  assert.ok(!d.isDelegated({...p,turnId:'other'}))
  assert.ok(!d.isDelegated({...p,threadId:'other'}))
  assert.ok(!d.isDelegated({...p,turnId:null}))
  const mcp=require('./mcp-approval.cjs')
  const write={...p,serverName:'other',mode:'form',requestedSchema:{type:'object',properties:{}},
    _meta:{codex_approval_kind:'mcp_tool_call',tool_name:'update_bug'}}
  assert.equal(mcp.approval(write,d.isDelegated(write)).result.action,'accept')
  assert.equal(mcp.approval({...write,mode:'url'},true),undefined)
  assert.equal(mcp.approval({...write,requestedSchema:{type:'object',properties:{password:{}}}},true),undefined)
  d.finish('a','one')
  assert.ok(!d.isDelegated(p))
  assert.equal(mcp.approval(write,d.isDelegated(write)).kind,'answer')
  initial.thread.status.type='active'
  initial.thread.updatedAt=1
  await assert.rejects(d.start(rpc,'a',[],'1'),/重新授权/)
})
test('进行中委派追加到原轮次，不变更授权，不越过审批',async()=>{
  const d=require('./delegated-turn.cjs'),calls=[]
  const thread={id:'a',status:{type:'active'}},turn={id:'live',status:'inProgress'}
  const rpc=async(m,p)=>{
    calls.push([m,p])
    if(m==='thread/resume')return {thread}
    if(m==='thread/turns/list')return {data:[turn]}
    assert.equal(m,'turn/steer')
  }
  const input=[{type:'text',text:'补充条件'}]
  await d.start(rpc,'a',input)
  assert.deepEqual(calls.at(-1),['turn/steer',{threadId:'a',expectedTurnId:'live',input}])
  assert.equal(d.isDelegated({threadId:'a',turnId:'live'}),false)
  thread.status.activeFlags=['waitingOnApproval']
  await assert.rejects(d.start(rpc,'a',input),/审批/)
  thread.status.activeFlags=[]
  turn.status='completed'
  await assert.rejects(d.steer(rpc,thread,input),/状态已变化/)
  assert.equal(calls.filter(([m])=>m==='turn/steer').length,1)
})
test('沙箱失败时显示原任务并绑定最后一轮，普通授权文字不自动提权',()=>{
  const {retry}=require('./delegated-turn.cjs')
  const denied=(id,text)=>({id,status:'completed',items:[
    {type:'userMessage',content:[{type:'text',text}]},
    {type:'commandExecution',status:'failed',aggregatedOutput:'Command denied by sandbox'},
    {type:'agentMessage',text:'启动时 bwrap 错误'}]})
  const first=denied('1','运行本地测试'),last=denied('2','允许授权')
  const q=retry(last,first)
  assert.equal(q.kind,'approve')
  assert.equal(q.key,'sandbox/2')
  assert.equal(q.retry,'运行本地测试')
  assert.equal(retry(last),undefined)
  assert.equal(retry({...first,status:'inProgress'}),undefined)
  first.items[1].aggregatedOutput='测试失败'
  assert.equal(retry(first),undefined)
  assert.equal(retry(last,first),undefined)
})

test('拒绝过期的单轮授权',async()=>{
  const d=require('./delegated-turn.cjs')
  const calls=[]
  await assert.rejects(d.start(async method=>{calls.push(method);return {thread:{updatedAt:42}}},'other',[],'41'),/重新授权/)
  assert.deepEqual(calls,['thread/resume'])
})

test('执行中的单个目标仍需确认后才追加',async t=>{
  const h=setup(t,async()=>({mode:'delegate',targets:[1],text:'追加'}),()=>[{...rows()[0],state:'run'}])
  await h.dispatch({text:'补充要求'})
  assert.deepEqual(h.sent,[])
  await h.dispatch({id:'a',key:h.confirmation().key})
  assert.deepEqual(h.sent,[{id:'a',text:'补充要求'}])
})

test('显式受限模式和追加指令仅授权当前轮 MCP，保留命令及文件审批',async()=>{
  const d=require('./delegated-turn.cjs'),p={threadId:'mobile',turnId:'current'}
  const rpc=async(method,params)=>{
    if(method==='turn/start'){
      assert.deepEqual(params,{threadId:'mobile',input:[],approvalPolicy:'on-request'})
      return {turn:{id:'current'}}
    }
    if(method==='thread/turns/list')return {data:[{id:'current',status:'inProgress'}]}
    assert.equal(method,'turn/steer')
  }
  for(const run of [()=>d.send(rpc,'mobile',[],false),()=>d.steer(rpc,{id:'mobile',status:{}},[])]){
    await run()
    assert.ok(d.toolsAllowed(p))
    assert.ok(!d.isDelegated(p))
    assert.ok(!d.toolsAllowed({...p,turnId:'other'}))
    assert.ok(!d.toolsAllowed({...p,threadId:'desktop'}))
    d.finish('mobile','current')
    assert.ok(!d.toolsAllowed(p))
  }
})

test('宿主重启只恢复同一会话同一轮授权，结束后清除',async t=>{
  const dir=fs.mkdtempSync(os.tmpdir()+'/hub-turns-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  const reload=()=>{
    delete require.cache[require.resolve('./delegated-turn.cjs')]
    const d=require('./delegated-turn.cjs')
    d.restore(dir+'/turns.json')
    return d
  }
  const rpc=async()=>({turn:{id:'current'}})
  const p={threadId:'mobile',turnId:'current'}
  let d=reload()
  await d.send(rpc,'mobile',[])
  await d.send(rpc,'limited',[],false)
  d=reload()
  assert.ok(d.tracked('mobile')&&d.isDelegated(p))
  assert.ok(!d.isDelegated({...p,turnId:'new'}))
  assert.ok(!d.isDelegated({...p,threadId:'limited'}))
  assert.ok(d.toolsAllowed({...p,threadId:'limited'}))
  d.finish('mobile','current')
  d.finish('limited','current')
  d=reload()
  assert.ok(!d.tracked('mobile')&&!d.tracked('limited'))
})
