const test=require('node:test'),assert=require('node:assert/strict')
const fs=require('node:fs'),os=require('node:os')
const reviewer=require('./semantic.cjs'),decision=require('./decisions.cjs')
function setup(t,model){
  const dir=fs.mkdtempSync(os.tmpdir()+'/hub-semantic-')
  t.after(()=>fs.rmSync(dir,{recursive:true}))
  return {review:reviewer(dir+'/cache',model),file:dir+'/cache'}
}
const chat=text=>[{who:'我',text:'帮我处理发布。'},{who:'Agent',text}]
const examples=['版本和目标都已核实，现在只差你点头，拿到许可我就切换到新版本。','发布完成，验证通过。后续有需要可以补一份报告。','部署已暂停。上海、成都两个机房只能先发一个，顺序由你定。','发布单还缺测试负责人的工号，填上后才能送审。']
test('同一回复只分析一次，重启复用，非最终回复不送模型',async t=>{
  let calls=0
  const {review,file}=setup(t,async({reply})=>{calls++;return {mode:'confirm',evidence:reply}})
  const args=['x',chat(examples[0]),'completed',Date.now()]
  const [a,b]=await Promise.all([review(...args),review(...args)])
  assert.equal(a.binary,true)
  assert.equal(a.key,b.key)
  assert.deepEqual(reviewer(file,assert.fail)(...args),a)
  assert.equal(review('x',args[1],'interrupted',Date.now()),undefined)
  assert.equal(review('x',[{who:'我',text:'继续'}],'completed',Date.now()),undefined)
  assert.equal(review('y',args[1],'completed',0),undefined)
  assert.equal(calls,1)
})
test('选项仅允许原文，模型编造、超时和敏感内容不产生授权',async t=>{
  const {review}=setup(t,async({reply})=>{
    assert.ok(!reply.includes('example_credentials'))
    if(reply.includes('超时'))throw Error()
    return reply.includes('机房')?{mode:'choose',evidence:'机房',options:['上海','伪造']}:
      {mode:'confirm',evidence:'虚构的证据'}
  })
  const ask=text=>review('x',chat(text),'completed',Date.now())
  assert.equal(await ask('token=example_credentials'),undefined)
  assert.equal(await ask('超时'),undefined)
  const q=await ask(examples[2])
  assert.equal(q.options,undefined)
  assert.equal(q.binary,false)
})
test('真实模型识别隐含批准、已完成、选项和补充信息',{skip:!process.env.LIVE},async t=>{
  const {review}=setup(t)
  const results=await Promise.all(examples.map((text,i)=>{
    const messages=chat(text)
    assert.equal(decision('x',messages),undefined)
    return review(String(i),messages,'completed',Date.now())
  }))
  assert.equal(results[0]?.binary,true)
  assert.equal(results[1],undefined)
  assert.deepEqual(results[2]?.options,['上海','成都'])
  assert.equal(results[3]?.binary,false)
  assert.equal(results[3]?.options,undefined)
})
