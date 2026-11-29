#!/usr/bin/env bash
set -euo pipefail
# Invoked as root only to create a private network namespace. Tests run as the runner user.
uid="$1"
gid="$2"
shift 2
[[ "$uid" =~ ^[0-9]+$ && "$gid" =~ ^[0-9]+$ && "$uid" != 0 ]]
ip link set lo up
python3 - <<'PY'
import errno, socket
# Netlink reports this namespace. An inherited /sys mount can still show host interfaces.
assert {name for _, name in socket.if_nameindex()} == {'lo'}, 'External interface detected; refusing tests'
with socket.socket() as listener:
    listener.bind(('127.0.0.1', 0))
    listener.listen(1)
    with socket.create_connection(listener.getsockname(), timeout=1):
        with listener.accept()[0]:
            pass
try:
    socket.create_connection(('192.0.2.1', 80), timeout=0.2)  # Documentation-only IP, no external route.
except OSError as error:
    assert error.errno == errno.ENETUNREACH, 'Unexpected external route state'
else:
    raise AssertionError('External network reachable; refusing tests')
print('CI_NETWORK_GUARD: loopback works; all external destinations are unreachable', flush=True)
PY
exec setpriv --reuid="$uid" --regid="$gid" --init-groups -- "$@"
