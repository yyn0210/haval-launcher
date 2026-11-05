# -*- coding: utf-8 -*-
"""gradle.properties 写入（含中文路径的 platform 密钥按 java.util.Properties unicode 转义规则）。"""
import io

key = 'D:/工作文件/00. 简洛/哈弗H6/车机/analysis/lingkongqiu/tools/keys/'

def esc(s):
    out = []
    for ch in s:
        o = ord(ch)
        if o > 126:
            out.append(chr(92) + 'u%04x' % o)
        else:
            out.append(ch)
    return ''.join(out)

TPL = (
    'org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8\n'
    'org.gradle.parallel=false\n'
    'org.gradle.daemon=true\n'
    'android.useAndroidX=false\n'
    'android.enableJetifier=false\n'
    '\n'
    '# platform signing keys (absolute paths injected via properties; not copied into repo)\n'
    'launcher.platformKey=KEYPATHplatform.pk8\n'
    'launcher.platformCert=KEYPATHplatform.x509.pem\n'
    'launcher.buildTools=D:/Android/Sdk/build-tools/35.0.0\n'
)

content = TPL.replace('KEYPATH', esc(key))
io.open('gradle.properties', 'w', encoding='ascii').write(content)
print(open('gradle.properties', encoding='ascii').read())
