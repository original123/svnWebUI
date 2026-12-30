#!/bin/sh
# 没有域名时，自己签一张 HTTPS 证书。用法：docker/make-cert.sh 输出目录 IP或域名 [更多IP或域名]
# 输出：server.crt、server.key 给 nginx；ca.crt 装到同事电脑上就不再提示不安全；ca.key 自己收好，不要放到服务器
set -eu
[ $# -ge 2 ] || { sed -n 2,3p "$0"; exit 1; }
umask 077
out=$1; shift
mkdir -p "$out"
for f in ca.crt server.crt server.key; do [ ! -e "$out/$f" ] || { echo "$out/$f 已存在，换个目录或先移走"; exit 1; }; done
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
san= limit= i=0
for h; do
  i=$((i + 1))
  case $h in
    *[!0-9.]*) san="$san,DNS:$h"; limit="$limit
permitted;DNS.$i=$h" ;;
    *) san="$san,IP:$h"; limit="$limit
permitted;IP.$i=$h/255.255.255.255" ;;
  esac
done
cat > "$t/c" <<X
[req]
distinguished_name=dn
prompt=no
[dn]
CN=svnWebUI CA $1
[ca]
basicConstraints=critical,CA:TRUE,pathlen:0
keyUsage=critical,keyCertSign,cRLSign
subjectKeyIdentifier=hash
nameConstraints=critical,@limit
[limit]$limit
[srv]
basicConstraints=critical,CA:FALSE
keyUsage=critical,digitalSignature
extendedKeyUsage=serverAuth
subjectKeyIdentifier=hash
authorityKeyIdentifier=keyid
subjectAltName=${san#,}
X
key() { openssl ecparam -name prime256v1 -genkey -noout -out "$1"; }
key "$out/ca.key"; key "$out/server.key"
# 根证书只对上面列出的地址有效，即使泄露也签不了别的网站
openssl req -new -x509 -sha256 -days 3650 -key "$out/ca.key" -config "$t/c" -extensions ca -out "$out/ca.crt"
openssl req -new -sha256 -key "$out/server.key" -config "$t/c" -subj "/CN=$1" -out "$t/s.csr"
openssl x509 -req -sha256 -days 820 -in "$t/s.csr" -CA "$out/ca.crt" -CAkey "$out/ca.key" -set_serial "0x$(openssl rand -hex 15)" -extfile "$t/c" -extensions srv -out "$t/s.crt" 2>/dev/null
openssl verify -CAfile "$out/ca.crt" "$t/s.crt" >/dev/null
cat "$t/s.crt" > "$out/server.crt"
echo "完成，有效期到 $(openssl x509 -in "$out/server.crt" -noout -enddate | cut -d= -f2)"
