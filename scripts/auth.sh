dpb_api() { curl -s -m 30 -H 'Content-Type: application/json' "$@"; }
dpb_field() { python3 -c 'import json,sys; print(json.load(sys.stdin).get(sys.argv[1]) or "")' "$1" 2>/dev/null; }
dpb_login() { dpb_api "$1/auth/login" -d "{\"email\":\"$2\",\"password\":\"$3\"}" | dpb_field accessToken; }
dpb_merchant_token() {
  local url=$1 token admin id
  token=$(dpb_login "$url" loja@dpb.local "$DPB_MERCHANT_PASSWORD")
  if [ -z "$token" ]; then
    admin=$(dpb_login "$url" admin@dpb.local "$DPB_ADMIN_PASSWORD")
    dpb_api "$url/auth/register" -d "{\"email\":\"loja@dpb.local\",\"password\":\"$DPB_MERCHANT_PASSWORD\",\"tradingName\":\"Loja Demo\",\"cnpj\":\"11222333000181\"}" > /dev/null
    id=$(dpb_api -H "Authorization: Bearer $admin" "$url/admin/merchants" \
      | python3 -c 'import json,sys; print(next(a["id"] for a in json.load(sys.stdin) if a["email"] == "loja@dpb.local"))' 2>/dev/null)
    [ -n "$id" ] && dpb_api -X POST -H "Authorization: Bearer $admin" "$url/admin/merchants/$id/approve" > /dev/null
    token=$(dpb_login "$url" loja@dpb.local "$DPB_MERCHANT_PASSWORD")
  fi
  echo "$token"
}
