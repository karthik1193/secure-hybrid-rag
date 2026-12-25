"""Dev only: mint an HS256 JWT for local testing. Never use in production."""
import argparse, os, time
import jwt  # PyJWT

parser = argparse.ArgumentParser()
parser.add_argument("--sub", required=True)
parser.add_argument("--departments", default="", help="comma separated, e.g. hr,finance")
parser.add_argument("--clearance", type=int, default=0, choices=range(0, 4))
parser.add_argument("--scope", default="", help="space separated OAuth2 scopes, e.g. documents:write (admin upload)")
parser.add_argument("--ttl", type=int, default=3600, help="seconds until expiry")
args = parser.parse_args()

secret = os.environ.get("RAG_JWT_SECRET")
if not secret:
    raise SystemExit("Set RAG_JWT_SECRET to the same value the app uses.")
now = int(time.time())
claims = {
    "sub": args.sub,
    "departments": [d for d in args.departments.split(",") if d],
    "clearance": args.clearance,
    "iat": now,                # issued at (seconds since epoch)
    "exp": now + args.ttl,     # Spring rejects the token after this
}
if args.scope:
    claims["scope"] = args.scope   # Spring turns each scope into a SCOPE_<name> authority
print(jwt.encode(claims, secret, algorithm="HS256"))
