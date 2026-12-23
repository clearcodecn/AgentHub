const test=require('node:test'),assert=require('node:assert/strict')
const {spawn}=require('node:child_process'),fs=require('node:fs'),os=require('node:os')
const http=require('node:http'),{once}=require('node:events')
test('Pi 执行中追加指令在同一进程进入下一次模型请求', {timeout:15000},async t=>{
  const dir=fs.mkdtempSync(os.tmpdir()+'/agenthub-pi-')
  const calls=[]
  const server=http.createServer(async(req,res)=>{
    let body=''
    for await(const chunk of req)body+=chunk
    calls.push(JSON.parse(body).messages)
    if(calls.length===1)await send('追加指令')
    res.writeHead(200,{'Content-Type':'text/event-stream'})
    for(const delta of [{role:'assistant',content:'OK'},{}])
      res.write('data: '+JSON.stringify({id:'mock',model:'mock',object:'chat.completion.chunk',choices:[{index:0,delta,finish_reason:delta.content?null:'stop'}]})+'\n\n')
    res.end('data: [DONE]\n\n')
  })
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  fs.writeFileSync(dir+'/models.json',JSON.stringify({providers:{mock:{baseUrl:'http://127.0.0.1:'+server.address().port+'/v1',
    api:'openai-completions',apiKey:'test',models:[{id:'mock'}]}}}))
  const proc=spawn('pi',['--mode','rpc','--no-session','-ne','-ns','-nc','--provider','mock','--model','mock'],
    {cwd:dir,env:{PATH:process.env.PATH,HOME:dir,PI_CODING_AGENT_DIR:dir}})
  t.after(()=>{proc.kill();server.close();fs.rmSync(dir,{recursive:true,force:true})})
  const {send,output}=require('./pi-rpc.cjs')(proc,()=>{})
  const closed=once(proc,'close')
  await send('开始')
  assert.equal((await closed)[0],0)
  assert.equal(calls.length,2)
  assert.match(JSON.stringify(calls[1].at(-1)),/追加指令/)
  assert.equal(output(),'OKOK')
})
