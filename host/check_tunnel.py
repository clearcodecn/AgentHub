from check import config
import base64, json, time, uuid, hmac, urllib.request as u, urllib.error

url='https://agent.example.invalid/codex'
class NoRedirect(u.HTTPRedirectHandler):
    def redirect_request(self,*args):
        return None
opener=u.build_opener(u.ProxyHandler({}),NoRedirect())

def request(**data):
    body=json.dumps(data).encode()
    prefix=str(int(time.time()*1000))+'.'+str(uuid.uuid4())+'.'
    signature=hmac.digest((config/'token').read_bytes().strip(),prefix.encode()+body,'sha256').hex()
    auth=base64.b64encode(b'agenthub:'+(config/'gateway').read_bytes().strip()).decode()
    return u.Request(url,body,{'Content-Type':'application/json','X-AgentHub-Signature':prefix+signature,'Authorization':'Basic '+auth})

def denied(req,status):
    try:
        with opener.open(req,timeout=10):
            raise AssertionError('unexpected authentication success')
    except urllib.error.HTTPError as e:
        assert e.code==status,e.code
        if status==401:
            assert e.headers.get('WWW-Authenticate')=='Basic realm="AgentHub"'

if __name__=='__main__':
    import argparse
    parser=argparse.ArgumentParser()
    parser.add_argument('--local',action='store_true')
    if parser.parse_args().local:
        url='http://127.0.0.1:9000/codex'
    denied(u.Request(url,b'{"op":"ping"}'),401)
    signed=request(op='ping')
    signed.remove_header('Authorization')
    denied(signed,401)
    basic=request(op='ping')
    basic.remove_header('X-agenthub-signature')
    denied(basic,403)
    ping=request(op='ping')
    with opener.open(ping,timeout=10) as response:
        assert json.load(response)=={'service':'AgentHub','ready':True}
    denied(ping,403)
    print('gateway, signature, ping and replay checks OK')
    start=time.monotonic()
    with opener.open(request(op='stream',id='hub'),timeout=12) as response:
        assert response.readline()==b'{}\n'
        print('stream first line',round(time.monotonic()-start,2))
        assert response.readline()
        print('stream next line',round(time.monotonic()-start,2))
