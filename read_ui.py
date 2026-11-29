import pathlib, re
s = pathlib.Path('window.xml').read_bytes().decode('utf-8')
texts = re.findall(r'text="([^"]+)"', s)
name = next((t for t in texts if t.endswith(', Name')), '')
print('NAME_CODEPOINTS:', [hex(ord(c)) for c in name])
for w in ['Привет', 'привет', 'Hello', 'Worthing', 'мир', 'Мир']:
    print('CONTAINS', w.encode('ascii', 'backslashreplace').decode(), w in name)
