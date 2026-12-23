const assert=require('node:assert/strict'),decision=require('./decisions.cjs')
const chat=[{who:'Agent',text:'选择青色还是蓝色？\n- 青色\n- 蓝色'}]
assert.equal(decision('a',chat).kind,'answer')
assert.equal(decision('a',chat,'interrupted'),undefined)
assert.notEqual(decision('a',chat).key,decision('b',chat).key)
assert.equal(decision('a',[...chat,{who:'我',text:'收到？'}]),undefined)
assert.equal(decision('a',[{who:'Agent',text:'已经完成。'}]),undefined)

assert.equal(decision('a',[{who:'Agent',text:'**请确认打 Tag 并发布。** 当前尚未触发部署。'}]).kind,'answer')
assert.equal(decision('a',[{who:'Agent',text:'是否继续部署？'}]).binary,true)
assert.equal(decision('a',chat).binary,false)

assert.equal(decision('a',[{who:'Agent',text:'构建完成，等待人工确认。'}]).binary,true)
assert.equal(decision('a',[{who:'Agent',text:'无需人工确认。'}]),undefined)
const verify=require('./signature.cjs'),crypto=require('node:crypto')
const key='x'.repeat(64),body='测试'
const prefix=Date.now()+'.'+crypto.randomUUID()+'.'
const header=prefix+crypto.createHmac('sha256',key).update(prefix+body).digest('hex')
assert.equal(verify(header,body+'1',key),false)
assert.equal(verify(header,body,key),true)
assert.equal(verify(header,body,key),false)
const paused=[{who:'Agent',text:'已核对：补丁仅涉及 3 个文件，25 项测试及检查通过。\n\n目前唯一缺项是**钉钉测试联系人**：通知甲、乙，还是两位？已发出选择问题。\n\n暂未提交或部署；确认联系人后继续完成发布、验证和通知。'}]
const contact=decision('a',paused)
assert.equal(contact.binary,false)
assert.deepEqual(contact.options,['甲','乙','两位'])
assert.equal(decision('a',chat).options,undefined)
assert.equal(contact.text,'目前唯一缺项是钉钉测试联系人：通知甲、乙，还是两位？')
assert.equal(decision('a',[...paused,{who:'我',text:'两位'}]),undefined)
assert.equal(decision('a',[{who:'Agent',text:'选择甲还是乙？已确认使用乙。'}]),undefined)
assert.equal(decision('a',[{who:'Agent',text:'为什么会超时？原因是连接池耗尽。'}]),undefined)
const fs=require('node:fs'),queries=require('./queries.cjs')
const dir=fs.mkdtempSync(require('node:os').tmpdir()+'/hub-query-')
try{
  const file=dir+'/queries.json',q=queries(file)
  for(const type of ['query','newTestQuery']){
    const settings=q.options(type)
    assert.equal(settings.sandbox,'danger-full-access')
    assert.equal(settings.approvalPolicy,'never')
    assert.match(settings.developerInstructions,/只读排查/)
    assert.match(settings.developerInstructions,type==='query'?/指定线上环境/:/禁止访问生产/)
    q.remember(type+'-id',type)
    assert.deepEqual(queries(file).resume(type+'-id'),settings)
  }
  assert.deepEqual(q.codex(),{sandbox:'danger-full-access',approvalPolicy:'never'})
  assert.throws(()=>q.codex('query'))
  for(const mode of ['read-only','workspace-write','danger-full-access']){
    q.remember(mode,'codex:'+mode)
    assert.deepEqual(queries(file).resume(mode),{sandbox:mode,approvalPolicy:mode==='danger-full-access'?'never':'on-request'})
  }
  q.remember('hub','dispatcher')
  assert.equal(queries(file).isDispatcher('hub'),true)
  assert.equal(q.isDispatcher('danger-full-access'),false)
  assert.equal(q.resume('hub').approvalPolicy,'never')
  assert.equal(q.resume('hub').sandbox,'danger-full-access')
  assert.deepEqual(q.options('newCodex'),{})
  assert.deepEqual(q.resume('unrelated'),{})
}finally{fs.rmSync(dir,{recursive:true})}
const release='已合入并推送 testing，9 项测试及国内构建全部通过。\n\nDTP 发布技能要求打 Tag 前确认版本。\n\n- 工单：#1003\n- 环境：国内 示例 testing\n- 版本：`m-v1.20.0.beta1`\n\n**确认创建该版本并部署吗？**\n\n目前尚未触发部署，不涉及海外及生产环境。'
assert.equal(decision('a',[{who:'Agent',text:release}]).binary,true)
assert.equal(decision('a',[{who:'Agent',text:release+'已确认。'}]),undefined)
assert.equal(decision('a',[{who:'Agent',text:'确认发布国内还是海外吗？'}]).binary,false)

const summary='结果？\n- '+ '1'.repeat(80)
assert.equal(decision('a',[{who:'Agent',text:summary+'\n已完成。'}]),undefined)
assert.equal(decision('a',[{who:'Agent',text:summary+'\n  • 其他'}]).kind,'answer')
const mcp=require('./mcp-approval.cjs')
const call={serverName:'zentao',mode:'form',requestedSchema:{type:'object',properties:{}},
  _meta:{codex_approval_kind:'mcp_tool_call',tool_name:'list_users',tool_params:{keyword:'demo'}}}
const approval=mcp.approval(call)
assert.equal(approval.kind,'answer')
assert.equal(approval.binary,true)
assert.match(approval.text,/zentao.*list_users.*\n.*demo/)
assert.deepEqual(mcp.reply('确认'),{action:'accept',content:{}})
assert.deepEqual(mcp.reply('拒绝'),{action:'decline',content:null})
assert.throws(()=>mcp.reply('不确认，请继续'))
assert.equal(mcp.approval({...call,mode:'url'}),undefined)
assert.equal(mcp.approval({...call,requestedSchema:{type:'object',properties:{name:{}}}}),undefined)
assert.equal(mcp.approval({...call,_meta:{...call._meta,tool_params:{token:'abc'}}}),undefined)

assert.deepEqual(mcp.approval(call,true),{result:{action:'accept',content:{}}})
assert.ok(mcp.approval({...call,_meta:{...call._meta,tool_name:'update_bug'}},true).result)
assert.equal(mcp.approval({...call,mode:'url'},true),undefined)
assert.equal(mcp.approval({...call,requestedSchema:{type:'object',properties:{name:{}}}},true),undefined)

const rollback='已核对工单 1001 的预发回退版本。\n\n按 `dtp-release` 回滚确认要求，**请确认是否按上述版本回退两地预发。**\n\n目前尚未触发回滚。'
const decide=text=>decision('rollback',[{who:'Agent',text}])
assert.equal(decide(rollback)?.binary,true)
assert.equal(decide(rollback)?.text,rollback)
assert.equal(decide('校验完成， 请确认回滚至上一版本。')?.binary,true)
assert.equal(decide('构建完成。请确认是否继续发布。')?.binary,true)
assert.equal(decide('按流程，请确认回退国内还是海外。')?.binary,false)
assert.equal(decide('无需确认是否回滚，尚未触发回滚。'),undefined)
assert.equal(decide('示例代码：```请确认是否执行。```'),undefined)
assert.equal(decide(rollback+'用户已确认，已完成回滚。'),undefined)
const releaseConflict='DTP 要求本次回滚单独确认冲突放行，之前的发布授权不能复用。\n\n**请确认放行 1005、1006 冲突并执行两地预发回滚。**'
assert.equal(decide(releaseConflict)?.binary,true)
assert.equal(decide('请确认启用本次变更。')?.binary,true)
assert.equal(decide(releaseConflict+'\n已确认并执行。'),undefined)
assert.equal(decision('a',[{who:'Agent',text:releaseConflict},{who:'我',text:'确认'}]),undefined)
assert.equal(decide('提示示例「请确认放行」。'),undefined)
