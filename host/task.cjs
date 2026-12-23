'use strict'
const stages={
  commandExecution:'执行命令',fileChange:'修改文件',mcpToolCall:'调用服务',
  dynamicToolCall:'调用工具',collabAgentToolCall:'协调子任务',webSearch:'检索资料',
  sleep:'等待外部结果',plan:'制定计划',reasoning:'分析中',userMessage:'已接收'
}
function task(row,turn,chat){
  const last=turn?.items?.at(-1)
  const note=turn?turn.items.findLast(x=>x.type==='agentMessage')?.text:chat.findLast(m=>m.who==='Agent')?.text
  let state=row.state
  if(state!=='wait'&&turn){
    state=({inProgress:'run',failed:'error',interrupted:'stopped',completed:'done'})[turn.status]||state
  }
  if(state==='idle'&&chat.at(-1)?.who==='Agent')state='done'
  const label=({wait:'等待确认',done:'本轮已结束',error:'执行失败',stopped:'已中断',idle:'空闲'})[state]
    ||(last?.type==='agentMessage'&&last.phase==='final_answer'?'生成回复':stages[last?.type]||'执行中')
  const steps=(turn?.items||[]).filter(x=>['commandExecution','fileChange','mcpToolCall','dynamicToolCall','webSearch','collabAgentToolCall'].includes(x.type))
    .map(x=>{
      const result=x.exitCode!=null&&x.exitCode!==0?'未通过':({completed:'已完成',failed:'失败',inProgress:'执行中',declined:'已拒绝',interrupted:'已中断'})[x.status]
      return stages[x.type]+(result?' · '+result:'')
    })
  return {steps:steps.length?steps:undefined,id:row.id,title:row.title,engine:row.engine,state,label,
    started:turn?.startedAt?turn.startedAt*1000:row.started||0,
    detail:String(state==='error'?turn?.error?.message||'执行出错':row.request?.text||note||'')
      .replace(/[*#`]/g,'').replace(/\s+/g,' ').trim().slice(0,160)}
}
module.exports=task
