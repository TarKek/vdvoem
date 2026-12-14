"""Read the SQL literals used by the production Room DAOs."""

import json
import re


def iter_queries(source):
    for expression, name in re.findall(
        r"@Query\((.*?)\)\s*(?:suspend\s+)?fun\s+(\w+)\(",
        source.read_text(encoding="utf-8"), re.S,
    ):
        literals = re.findall(r'""".*?"""|"(?:\\.|[^"\\])*"', expression, re.S)
        yield name, ''.join(
            part[3:-3] if part.startswith('"""') else json.loads(part)
            for part in literals
        ).strip()


def queries(source):
    return dict(iter_queries(source))
