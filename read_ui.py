import pathlib, re, sys
p = sys.argv[1] if len(sys.argv) > 1 else 'window.xml'
s = pathlib.Path(p).read_bytes().decode('utf-8')
texts = [t for t in re.findall(r'text="([^"]*)"', s) if t]
print('FILE:', p)
print('TEXTS:', [t.encode('ascii', 'backslashreplace').decode() for t in texts])
name = next((t for t in texts if t.endswith(', Name')), texts[0] if texts else '')
print('FIELD_CODEPOINTS:', [hex(ord(c)) for c in name])
