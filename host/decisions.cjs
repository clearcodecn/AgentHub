const {createHash}=require('node:crypto')
function decision(id,chat,status) {
  if(status==='interrupted')return
  const m=chat.at(-1)
  if(m?.who!=='Agent')return
  const text=m.text.trim()
  const prompt=text.replace(/\*\*/g,'').replace(/```[\s\S]*?```/g,'')
  const question=prompt.match(/[^。！？?\n]{1,320}[？?]/gu)?.at(-1)?.trim()
  const request=/(?:^|[\n，,。！？!?；;：:])[ \t]*(?:[-•][ \t]*)?请确认/gu
  const explicit=Array.from(prompt.matchAll(request)).at(-1)
  const end=Math.max(question?prompt.lastIndexOf(question)+question.length:0,explicit?explicit.index+explicit[0].length:0)
  const tail=end?prompt.slice(end):''
  if(/(?:已确认|已选定|已解决|已收到.{0,12}答复|无需.{0,6}确认|不需要.{0,6}确认|不用.{0,6}确认)/.test(tail)&&!/(?:等待|仍需|请)(?:你|您|人工|用户)?确认/.test(tail))return
  const choice=/还是|请选择|请你选择|哪个|哪一个|哪位|哪些|哪种|哪项|如何选择/
  const pending=/已发出(?:选择|确认)问题|(?:确认|选择|指定|补充|回复)[^。！？?\n]{0,28}后(?:再|才|将|即可)?继续|(?:等待|仍需|还需|需要|请)(?:你|您|人工|用户)(?:进行)?(?:确认|选择|指定|补充|决定|回复)/
  const confirm=!!question&&/^(?:请|是否|能否)?确认[^？?。！\n]{0,100}(?:吗|么)[？?]$/.test(question)
  const embedded=question&&(confirm||pending.test(prompt)||choice.test(question)||/(?:暂未|尚未|暂停|暂缓|停止)(?:提交|部署|执行|发布|操作|推进)/.test(tail))
  const endsWithQuestion=/[？?]/.test(prompt)&&prompt.slice(Math.max(prompt.lastIndexOf('？'),prompt.lastIndexOf('?'))+1)
    .split('\n').every(line=>!line.trim()||/^[-•\d]/.test(line.trimStart()))
  if(!explicit&&!embedded&&!endsWithQuestion&&!/(?:等待|需要|请)(?:你|您|人工|用户)(?:进行)?确认|(?:^|\n)(?:需要确认|请确认|等待决策|需要决策|请你选择)[：:，]/u.test(prompt)&&!pending.test(prompt))return
  if(!question&&/(?:无需|不需要|不用)(?:你|您|人工|用户)?确认/.test(prompt))return
  const key=decision.key(id,chat)
  const binary=(confirm||/(?:(?:等待|需要|请)(?:你|您|人工|用户)确认|请确认|是否(?:继续|同意|确认|允许|执行|发布|部署)|可以继续吗|确认发送吗)/.test(prompt))&&!choice.test(prompt)
  const contacts=question?.match(/(?:通知|发给)\s*([\p{L}]{1,8})\s*、\s*([\p{L}]{1,8})\s*[，,]?\s*还是两位[？?]$/u)
  const options=contacts&&contacts[1]!==contacts[2]?[contacts[1],contacts[2],'两位']:undefined
  return {key,kind:'answer',binary,options,text:embedded&&tail.trim()&&!binary?question:text.slice(-1200)}
}
decision.key=(id,chat)=>createHash('sha256').update(JSON.stringify([id,chat.slice(-2)])).digest('hex')
module.exports=decision
