import subprocess,re,time,os
def sh(*a): return subprocess.run(['adb','shell',*a],capture_output=True,text=True).stdout
os.makedirs('shots',exist_ok=True)
def shot(n):
    open(f'shots/{n}.png','wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout); print('shot',n,flush=True)
def dump():
    for _ in range(4):
        sh('uiautomator','dump','/sdcard/u.xml'); x=sh('cat','/sdcard/u.xml')
        if '<node' in x: return x
        time.sleep(1)
    return ''
def tap(label,wait=1.5,last=False):
    ns=re.findall(r'<node[^>]*>',dump())
    for n in (ns[::-1] if last else ns):
        if f'text="{label}' in n or f'content-desc="{label}' in n:
            a,b,c,d=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())
            sh('input','tap',str((a+c)//2),str((b+d)//2)); time.sleep(wait); return True
    print('NO ENCONTRADO',label,flush=True); return False
def swipe(): sh('input','swipe','540','1700','540','700','500'); time.sleep(1.5)
def tabgo(n):
    sh('am','force-stop','com.vozlab.app'); sh('am','start','-W','-n','com.vozlab.app/.MainActivity','--ei','tab',str(n)); time.sleep(4)
sh('pm','grant','com.vozlab.app','android.permission.RECORD_AUDIO'); sh('logcat','-c')
sh('settings','put','secure','immersive_mode_confirmations','confirmed')
tabgo(1); shot('10_texto')
tap('Hablar',2); time.sleep(6); swipe(); shot('11_texto_resultado')
tap('Usar en Efectos',3); shot('00_efectos')
tap('Robot',1.2); shot('01_efectos_sonando'); time.sleep(4); swipe(); shot('02_efectos_ajustes'); swipe(); shot('03_efectos_fin')
tabgo(0); shot('04_efectos_vacio')
tabgo(2); shot('20_silabas'); tap('Lista básica'); tap('Entendido'); shot('21_silabas')
tabgo(3); shot('30_mas')
tabgo(4); shot('40_libro'); tap('Entendido'); swipe(); shot('41_libro'); tap('Ajustar el efecto'); swipe(); shot('42_libro')
tabgo(5); tap('Entendido'); shot('50_cantar'); tap('Cantar',4,True); shot('51_cantar'); time.sleep(6); tap('Vocoder'); shot('52_cantar')
tabgo(6); shot('60_vivo'); tap('Entendido'); tap('Iniciar en vivo',3); shot('61_vivo'); swipe(); shot('62_vivo')
tabgo(7); shot('70_boca'); tap('Entendido'); shot('71_boca')
tabgo(0); tap('Grabar',2); shot('80_grabando'); tap('Detener grabación',3); shot('81_grabado'); swipe(); tap('Guardar efecto',2); shot('82_dialogo')
tabgo(4); tap('Leer en voz alta',12,True); shot('43_libro_leyendo')
sh('settings','put','system','font_scale','1.3'); sh('wm','density','480')
tabgo(0); shot('90_grande'); tabgo(2); shot('91_grande'); tabgo(5); shot('92_grande'); tabgo(1); swipe(); shot('93_grande')
open('shots/log.txt','w').write(sh('logcat','-d','-s','AndroidRuntime:E','VozLab:*'))
