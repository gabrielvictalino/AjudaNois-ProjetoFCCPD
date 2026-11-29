#!/usr/bin/env python3
"""Preserva a topologia do projeto; recusa conflito em uma exchange/fila já existente."""
import json
import sys
from pathlib import Path
if len(sys.argv) != 3:
    raise SystemExit('Uso: python3 mesclar_definitions.py rabbitmq/definitions.json rabbitmq/definitions.novo.json')
base_path, output_path = map(Path, sys.argv[1:])
base = json.loads(base_path.read_text())
fragment = json.loads(Path(__file__).with_name('definitions.aluno.json').read_text())
if not any(x['name'] == 'ajudanois.eventos' and x['vhost'] == '/' and x['type'] == 'topic' for x in base.get('exchanges', [])):
    raise SystemExit('A exchange topic ajudanois.eventos no vhost / precisa existir no definitions original.')
for kind in ('exchanges', 'queues', 'bindings'):
    items = base.setdefault(kind, [])
    fields = ('vhost','name') if kind != 'bindings' else ('vhost','source','destination','destination_type','routing_key','arguments')
    for new in fragment[kind]:
        matches = [x for x in items if all(x.get(k, {} if k == 'arguments' else None) == new.get(k) for k in fields)]
        if matches:
            for x in matches:
                if any(x.get(k, {} if k == 'arguments' else None) != v for k,v in new.items()):
                    raise SystemExit(f'Conflito em {kind}: {new}. Revise antes de mesclar.')
        else:
            items.append(new)
output_path.write_text(json.dumps(base, indent=2, ensure_ascii=False)+'\n')
