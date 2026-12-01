#!/bin/bash
# Summarise a TV capture: domains looked up, TLS server names, destinations and upload volume.
# Run:  ./tv_analyse.sh captures/tv_XXXX.pcap
F="${1:-$(ls -t "$(dirname "$0")"/captures/*.pcap | head -1)}"
TV="${TV_IP:-192.168.1.187}"
echo "File: $F"; echo

echo "===== DNS NAMES THE TV LOOKED UP (count) ====="
tshark -r "$F" -Y "dns.flags.response==0 && ip.src==$TV" -T fields -e dns.qry.name 2>/dev/null | sort | uniq -c | sort -rn

echo; echo "===== TLS / QUIC SERVER NAMES (encrypted connections) ====="
tshark -r "$F" -Y "ip.src==$TV && (tls.handshake.extensions_server_name || quic)" -T fields -e tls.handshake.extensions_server_name 2>/dev/null | grep . | sort | uniq -c | sort -rn

echo; echo "===== PLAIN HTTP REQUESTS (unencrypted — readable by anyone) ====="
tshark -r "$F" -Y "http.request && ip.src==$TV" -T fields -e http.request.method -e http.host -e http.request.uri 2>/dev/null | sort | uniq -c | sort -rn | head -50

echo; echo "===== DATA SENT BY TV, PER DESTINATION IP (bytes) ====="
tshark -r "$F" -Y "ip.src==$TV" -T fields -e ip.dst -e frame.len 2>/dev/null \
 | awk '{b[$1]+=$2; n[$1]++} END {for (i in b) printf "%12d bytes  %6d pkts  %s\n", b[i], n[i], i}' | sort -rn | head -40

echo; echo "===== DESTINATION PORTS ====="
tshark -r "$F" -Y "ip.src==$TV" -T fields -e tcp.dstport -e udp.dstport 2>/dev/null | tr '\t' '\n' | grep . | sort | uniq -c | sort -rn | head -20

echo; echo "===== DNS ANSWERS (name -> IP) ====="
tshark -r "$F" -Y "dns.flags.response==1" -T fields -e dns.qry.name -e dns.a 2>/dev/null | sort -u | head -80
