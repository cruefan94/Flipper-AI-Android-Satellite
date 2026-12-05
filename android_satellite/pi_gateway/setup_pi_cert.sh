#!/bin/sh
set -eu
if [ "$#" -ne 1 ]; then echo 'Usage: sh setup_pi_cert.sh PI_LAN_IP' >&2; exit 2; fi
ip=$(python3 -c 'import sys; from pi_gateway import private_address; print(private_address(sys.argv[1]))' "$1")
umask 077
mkdir pi_tls
openssl req -x509 -newkey rsa:2048 -sha256 -days 365 -nodes -keyout pi_tls/key.pem -out pi_tls/cert.pem -subj "/CN=$ip" -addext "subjectAltName=IP:$ip" -addext 'extendedKeyUsage=serverAuth' -addext 'basicConstraints=critical,CA:FALSE'
openssl x509 -in pi_tls/cert.pem -noout -fingerprint -sha256
