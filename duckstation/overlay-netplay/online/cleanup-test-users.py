import json
p = '/var/lib/ps1netlobby/users.json'
d = json.load(open(p))
for k in list(d):
    if k.startswith(('testa', 'testb', 'dbg')):
        d.pop(k)
json.dump(d, open(p, 'w'), indent=1, ensure_ascii=False)
print('users left:', len(d))
