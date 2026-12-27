"""Apply the 10.5.1 resource and updater changes to apktool-decoded SWAG 10.5.0."""
from pathlib import Path
import re
import sys

BRAND = re.compile(r'(?<![\w./_-])mochy(?: music)?(?![\w/-]|\.[A-Za-z])', re.I)
def label(value):
    value = value.replace('MOCHYMOCHYMOCHY', 'SWAGSWAGSWAGSWAG')
    return BRAND.sub('SWAG', value)

def resources(root):
    count = 0
    for p in root.glob('values*/*.xml'):
        text = p.read_text()
        if 'mochy' not in text.lower():
            continue
        def change(m):
            nonlocal count
            name, value = m.groups()
            if 'license' in name or 'copyright' in name:
                return m[0]
            updated = label(value)
            if value != updated:
                count += 1
            return name + updated + '</string>'
        new = re.sub(r'(<string\s+[^>]*>)(.*?)</string>', change, text, flags=re.S)
        if new != text:
            p.write_text(new)
    print('Changed string resources:', count)
    drawable = root / 'drawable'
    wave = (Path(__file__).resolve().parents[2] / 'app/src/main/res/drawable/swag_wave.xml').read_text()
    for icon in ['ic_mochy_mark','ic_splash_mark','ic_launcher_monochrome','mochy_notification']:
        file = drawable / (icon + '.xml')
        if file.exists():
            file.write_text(wave.replace('#CAFF59', '#FFFFFF') if icon != 'ic_splash_mark' else wave)

def literal(m):
    value = m[1]
    value = value.replace('10.5.0 build#1327','10.5.1 build#1328').replace('1328 (87)', '1328 (88)')
    value = value.replace('https://realidkroo.github.io/Mochy-Music/wiki/#modules-types','https://github.com/SosnovskiyBogdan/SWAG/blob/main/modules/README.md')
    value = value.replace('realidkroo/Mochy-Music', 'SosnovskiyBogdan/SWAG')
    if value not in ('mochy', 'Mochy Backups', 'Mochy backup') and not any(x in value for x in ('://','function()', 'X-Mochy', 'regex', 'GNU General', 'mochy expects api', '(^|')):
        value = label(value)
    return '"' + value + '"'

def patch(root):
    meta = root / 'apktool.yml'
    text = meta.read_text()
    if 'versionCode: 87' not in text or '10.5.0 build#1327' not in text:
        raise ValueError('Expected SWAG 10.5.0 (87)')
    meta.write_text(text.replace('versionCode: 87','versionCode: 88').replace('10.5.0 build#1327','10.5.1 build#1328'))
    resources(root / 'res')
    for p in root.glob('smali*/**/*.smali'):
        data = p.read_bytes()
        if b'mochy' not in data.lower() and b'10.5.0' not in data:
            continue
        text = data.decode()
        new = re.sub(r'(?<=, )"([^"\n]*)"$',literal,text,flags=re.M)
        if new != text:
            p.write_text(new)
    assert '"/SosnovskiyBogdan/SWAG/"' in (root/'smali/hc/a.smali').read_text()
    assert 'SosnovskiyBogdan/SWAG/releases?per_page=20' in (root/'smali/bd/a.smali').read_text()
    with (root/'assets/SWAG-NOTICE.txt').open('a') as f:
        f.write('SWAG 10.5.1 (88): updated branding and GitHub Releases integration.\n')

if __name__ == '__main__':
    patch(Path(sys.argv[1]))
