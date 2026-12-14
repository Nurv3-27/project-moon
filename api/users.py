from http.server import BaseHTTPRequestHandler
import json
import os
import sys

current_dir = os.path.dirname(os.path.abspath(__file__))
if current_dir not in sys.path:
    sys.path.insert(0, current_dir)

from _auth import USERS_FILE, load_users, save_users, send_response_json, handle_cors_options

class handler(BaseHTTPRequestHandler):
    def do_OPTIONS(self):
        handle_cors_options(self)

    def do_GET(self):
        users = [{k: v for k, v in u.items() if k not in ('password', 'pwHash')}
                 for u in load_users() if isinstance(u, dict)]
        return send_response_json(self, users)

    def do_POST(self):
        # Profile/stat sync only. Credentials, ids and roles are owned by the server and can never
        # be overwritten (or created) through this endpoint - accounts are created via /api/auth/signup.
        try:
            n = int(self.headers.get('Content-Length', 0))
            incoming = json.loads(self.rfile.read(n) or b'[]')
            if not isinstance(incoming, list):
                incoming = []
            existing = load_users()
            by_name = {str(u.get('username', '')).lower(): u for u in existing}
            protected = ('password', 'pwHash', 'id', 'role', 'isAdmin', 'username')
            for inc in incoming:
                if not isinstance(inc, dict):
                    continue
                cur = by_name.get(str(inc.get('username', '')).lower())
                if not cur:
                    continue
                for k, v in inc.items():
                    if k not in protected:
                        cur[k] = v
            save_users(existing)
            return send_response_json(self, {'status': 'ok'})
        except Exception as e:
            return send_response_json(self, {'error': str(e)}, status=500)

