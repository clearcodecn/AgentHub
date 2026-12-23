'use strict'
function approval(p,authorized=false){
  const meta=p._meta, schema=p.requestedSchema
  if(p.mode!=='form'||meta?.codex_approval_kind!=='mcp_tool_call'||!meta.tool_name||
      schema?.type!=='object'||Object.keys(schema.properties||{}).length||schema.required?.length)return
  if(authorized)return {result:reply('确认')}
  const args=JSON.stringify(meta.tool_params??{})
  if(args.length>2000||/password|secret|token|authorization|api[_-]?key|cookie|密码|密钥/i.test(args))return
  return {kind:'answer',binary:true,mcp:true,questions:[],
    text:'仅允许本次调用 '+p.serverName+' / '+meta.tool_name+'？\n参数 '+args+'\n请回复「确认」或「取消」。'}
}
function reply(text){
  const value=typeof text==='string'?text.trim():''
  if(['确认','同意','允许','允许本次','批准','授权'].includes(value))return {action:'accept',content:{}}
  if(['取消','拒绝','不同意','不允许'].includes(value))return {action:'decline',content:null}
  throw Error('请仅回复「确认」或「取消」，未提交授权')
}
module.exports={approval,reply}
