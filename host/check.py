from pathlib import Path
import ssl,json,urllib.request as u
config=Path.home()/'.config/agenthub'
ctx=ssl.create_default_context(cafile=str(config/'cert.pem'))
opener=u.build_opener(u.ProxyHandler({}),u.HTTPSHandler(context=ctx))
def call(**params):
 req=u.Request('https://192.0.2.10:39437/',json.dumps(params).encode(),{'Authorization':'Bearer '+(config/'token').read_text().strip()})
 try:
  with opener.open(req,timeout=25) as response:return json.load(response)
 except u.HTTPError as e:raise ValueError(e.read().decode())
if __name__=='__main__':
 data=call(op='list')
 assert not data['error'],data['error']
 for engine in ['Codex','Pi']:
  rows=[t for t in data['rows'] if t['engine']==engine]
  print(engine,len(rows))
  chat=call(op='chat',id=rows[0]['id'])['chat']
  assert chat and all(m['who'] in ('我','Agent') for m in chat)
