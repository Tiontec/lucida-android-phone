"""Run on the owner's trusted computer with Python 3.9+, JDK and gh."""
import base64, getpass, hashlib, json, os, subprocess, sys
from pathlib import Path

repo = 'Tiontec/lucida-android-phone'
env = 'android-release'
prefix = f'repos/{repo}'
store = Path.home() / '.lucida-signing' / 'android-release.p12'
alias = 'lucida-release'

def gh(*args, data=None):
    return subprocess.run(['gh', *args], input=data, stdout=subprocess.PIPE,
                          check=True).stdout

def api(path):
    return json.loads(gh('api',prefix+'/'+path))

def keytool(password,*args):
    return subprocess.run(['keytool',*args,'-keystore',str(store),'-storetype','PKCS12',
        '-alias',alias,'-storepass:env','LUCIDA_TEMP_PASS'],
        env=dict(os.environ,LUCIDA_TEMP_PASS=password),stdout=subprocess.PIPE,check=True).stdout

def main():
    if not sys.stdin.isatty() or os.getenv('CI'):
        sys.exit('请在个人电脑的交互终端运行。')
    os.umask(0o077)
    policy=api('environments/'+env+'/deployment-branch-policies')
    if policy['total_count']!=1 or policy['branch_policies'][0]['name']!=env or policy['branch_policies'][0]['type']!='branch' or not api('branches/'+env)['protected']:
        sys.exit('请检查正式分支与环境保护规则。')
    secrets=api('environments/'+env+'/secrets?per_page=100')
    variables=json.loads(gh('api','--paginate','--slurp',prefix+'/actions/variables?per_page=100'))
    settings={v['name']:v['value'] for page in variables for v in page['variables'] if v['name'] in ('LUCIDA_CERT_SHA256','LUCIDA_AUTO_SIGN')}
    if settings.get('LUCIDA_AUTO_SIGN')!='enabled':
        sys.exit('请先核对仓库开关 LUCIDA_AUTO_SIGN。')
    pin=settings.get('LUCIDA_CERT_SHA256')
    if secrets['total_count'] and not pin:
        sys.exit('环境已有密钥但缺少指纹，请由管理员核对，未覆盖。')
    if pin and not store.exists():
        sys.exit('已有签名配置，请先恢复原备份，禁止重新生成。')
    if not store.exists():
        password=getpass.getpass('新密钥库密码（请用密码管理器保存，至少 20 位随机可打印 ASCII 字符）: ')
        if len(password)<20 or not password.isascii() or not password.isprintable() or password!=password.strip() or password!=getpass.getpass('再次输入密码: '):
            sys.exit('密码不符合要求或两次输入不一致。')
        store.parent.mkdir(mode=0o700,parents=True,exist_ok=True)
        keytool(password,'-genkeypair','-keyalg','RSA','-keysize','3072','-validity','15000',
                '-dname','CN=Lucida Android Release, O=Tiontec','-noprompt')
    else:
        password=getpass.getpass('请输入已保存的密钥库密码: ')
    digest=hashlib.sha256(keytool(password,'-exportcert')).hexdigest()
    if pin and pin!=digest:
        sys.exit('本机证书与仓库指纹不符，未覆盖。')
    print('加密密钥库',store,'\n公开证书 SHA-256',digest)
    if input('请将密钥库和密码分开备份。完成后输入 BACKED-UP 以配置 GitHub: ')!='BACKED-UP':
        sys.exit('保留本机密钥库，未上传。')
    if not pin:
        gh('variable','set','LUCIDA_CERT_SHA256','-R',repo,'--body',digest)
    if api('actions/variables/LUCIDA_CERT_SHA256')['value']!=digest:
        sys.exit('仓库指纹未生效。')
    values={'LUCIDA_KEY_ALIAS':alias.encode(),'LUCIDA_STORE_PASS':password.encode(),
            'LUCIDA_KEY_PASS':password.encode(),'LUCIDA_STORE_B64':base64.b64encode(store.read_bytes())}
    for name,value in values.items():
        gh('secret','set',name,'-R',repo,'--env',env,data=value)
    names={x['name'] for x in api('environments/'+env+'/secrets?per_page=100')['secrets']}
    if not values.keys()<=names:
        sys.exit('请检查环境密钥名称。')
    print('环境密钥已配置，请重新运行 android-release 分支最新工作流的全部作业。')

if __name__=='__main__':
    main()
