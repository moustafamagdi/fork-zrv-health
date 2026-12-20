"""Run from the repo root on a disposable API 36 emulator after a clean Arabic launch.
Use python .github/scripts/journal-test.py ar. A synthetic partial receipt is left on the emulator.
"""
import runpy,sys,time,re,xml.etree.ElementTree as ET
d=runpy.run_path('.github/scripts/upgrade-test.py')
adb=d['adb']
assert adb('shell','getprop','ro.kernel.qemu')=='1'
def tree():
    time.sleep(.6)
    adb('shell','rm','-f','/sdcard/test-zrv.xml')
    adb('shell','uiautomator','dump','/sdcard/test-zrv.xml')
    return list(ET.fromstring(adb('shell','cat','/sdcard/test-zrv.xml')).iter('node'))
def get(label):
    for n in tree():
        if n.get('text','').lower()==label.lower() or n.get('resource-id','').endswith('/'+label): return n
    raise ValueError('Missing '+label)
def tap(label):
    n=get(label)
    x,y,X,Y=map(int,re.findall(r'\d+',n.get('bounds')))
    adb('shell','input','tap',str((x+X)//2),str((y+Y)//2))
def entry(label,value,replace=False):
    tap(label)
    time.sleep(.6)
    if replace:
        adb('shell','input','keyevent','KEYCODE_MOVE_END')
        for i in range(7): adb('shell','input','keyevent','KEYCODE_DEL')
    adb('shell','input','text',value)
    time.sleep(.3)
    adb('shell','input','keyevent','4')
    time.sleep(.5)
if 'ar' in sys.argv:
    tap('languageToggleButton')
    time.sleep(1.5)
tap('simpleSummaryStrip')
tap('Fuel journal')
tap('Record fill-up')
tap('button1')
assert get('Litres filled') is not None
print('Blank form retained',flush=True)
entry('Litres filled','61')
tap('button1')
tap('button2')
assert get('61') is not None
print('Outlier review cancel preserved 61',flush=True)
entry('61','15',True)
tap('button1')
time.sleep(3)
tap('simpleSummaryStrip')
tap('Fuel journal')
tap('Correct last fill-up')
entry('15.0','16',True)
tap('button1')
time.sleep(3)
tap('simpleSummaryStrip')
tap('Fuel journal')
texts=[n.get('text','') for n in tree()]
assert sum('Partial' in s and '16.0 L' in s for s in texts)==1
assert any('Previously' in s and '15.0 L' in s for s in texts)
print('One corrected partial receipt and previous amount confirmed')
