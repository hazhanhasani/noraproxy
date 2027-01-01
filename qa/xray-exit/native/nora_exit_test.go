package libv2ray

import (
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/binary"
	"encoding/json"
	"io"
	"math/big"
	"net"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync/atomic"
	"testing"
	"time"
)

const noraTestHost = "nora-exit.invalid"

func noraTestTLS(t *testing.T) (tls.Certificate, *tls.Config) {
	t.Helper()
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	tmpl := &x509.Certificate{SerialNumber: big.NewInt(1), Subject: pkix.Name{CommonName: noraTestHost}, DNSNames: []string{noraTestHost},
		NotBefore: time.Now().Add(-time.Hour), NotAfter: time.Now().Add(time.Hour), KeyUsage: x509.KeyUsageDigitalSignature | x509.KeyUsageCertSign,
		ExtKeyUsage: []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth}, BasicConstraintsValid: true, IsCA: true}
	der, err := x509.CreateCertificate(rand.Reader, tmpl, tmpl, &key.PublicKey, key)
	if err != nil {
		t.Fatal(err)
	}
	cert, err := x509.ParseCertificate(der)
	if err != nil {
		t.Fatal(err)
	}
	roots := x509.NewCertPool()
	roots.AddCert(cert)
	return tls.Certificate{Certificate: [][]byte{der}, PrivateKey: key}, &tls.Config{RootCAs: roots, MinVersion: tls.VersionTLS12}
}

// A real SOCKS5 endpoint accepts only the reserved fixture hostname and maps it
// to the actual local TLS origin. No real DNS, public IP lookup or external traffic.
func noraTestSOCKS(t *testing.T, origin string) (int, *atomic.Int32) {
	t.Helper()
	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { listener.Close() })
	count := new(atomic.Int32)
	go func() {
		for {
			conn, err := listener.Accept()
			if err != nil {
				return
			}
			go func(c net.Conn) {
				defer c.Close()
				c.SetDeadline(time.Now().Add(12 * time.Second))
				greeting := make([]byte, 2)
				if _, err := io.ReadFull(c, greeting); err != nil || greeting[0] != 5 {
					return
				}
				methods := make([]byte, int(greeting[1]))
				if _, err := io.ReadFull(c, methods); err != nil {
					return
				}
				if _, err := c.Write([]byte{5, 0}); err != nil {
					return
				}
				head := make([]byte, 5)
				if _, err := io.ReadFull(c, head); err != nil || head[0] != 5 || head[1] != 1 || head[3] != 3 {
					return
				}
				hostport := make([]byte, int(head[4])+2)
				if _, err := io.ReadFull(c, hostport); err != nil {
					return
				}
				if string(hostport[:len(hostport)-2]) != noraTestHost || binary.BigEndian.Uint16(hostport[len(hostport)-2:]) != 443 {
					return
				}
				count.Add(1)
				remote, err := net.DialTimeout("tcp", origin, time.Second)
				if err != nil {
					return
				}
				defer remote.Close()
				remote.SetDeadline(time.Now().Add(12 * time.Second))
				if _, err := c.Write([]byte{5, 0, 0, 1, 127, 0, 0, 1, 0, 0}); err != nil {
					return
				}
				done := make(chan struct{})
				go func() { io.Copy(remote, c); remote.Close(); close(done) }()
				io.Copy(c, remote)
				c.Close()
				<-done
			}(conn)
		}
	}()
	return listener.Addr().(*net.TCPAddr).Port, count
}

func noraTestCore(t *testing.T, port int, primary string) *CoreController {
	t.Helper()
	out := []map[string]any{{"tag": "direct", "protocol": "freedom"}}
	if primary == "socks" {
		out = append(out, map[string]any{"tag": "proxy", "protocol": "socks", "settings": map[string]any{"servers": []map[string]any{{"address": "127.0.0.1", "port": port}}}})
	} else if primary == "direct" {
		out = append(out, map[string]any{"tag": "proxy", "protocol": "freedom"})
	}
	cfg := map[string]any{"log": map[string]any{"loglevel": "none"}, "inbounds": []any{}, "outbounds": out, "routing": map[string]any{"domainStrategy": "AsIs", "rules": []map[string]any{{"type": "field", "network": "tcp", "outboundTag": "direct"}}}}
	data, err := json.Marshal(cfg)
	if err != nil {
		t.Fatal(err)
	}
	core := NewCoreController(nil)
	if err := core.StartLoop(string(data), 0); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { core.StopLoop() })
	return core
}

func TestNoraExitForcedActualCoreAndTLS(t *testing.T) {
	cert, trust := noraTestTLS(t)
	var gets atomic.Int32
	origin := httptest.NewUnstartedServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		gets.Add(1)
		switch r.URL.Path {
		case "/geoip":
			io.WriteString(w, `{"ip":"8.8.8.8","country_code":"DE"}`)
		case "/redirect":
			http.Redirect(w, r, "https://nora-exit.invalid/geoip", 302)
		case "/oversize":
			io.WriteString(w, strings.Repeat("x", 70000))
		default:
			w.WriteHeader(404)
		}
	}))
	origin.TLS = &tls.Config{Certificates: []tls.Certificate{cert}}
	origin.StartTLS()
	defer origin.Close()
	port, connects := noraTestSOCKS(t, origin.Listener.Addr().String())
	core := noraTestCore(t, port, "socks")
	base := "https://" + noraTestHost
	body, err := core.fetchNoraExit(base+"/geoip", trust)
	if err != nil || body != `{"ip":"8.8.8.8","country_code":"DE"}` {
		t.Fatalf("valid TLS request failed: %v", err)
	}
	if connects.Load() != 1 || gets.Load() != 1 {
		t.Fatalf("not exactly one tunneled request: %d / %d", connects.Load(), gets.Load())
	}
	if _, err := core.fetchNoraExit(base+"/redirect", trust); err == nil {
		t.Fatal("redirect accepted")
	}
	if connects.Load() != 2 || gets.Load() != 2 {
		t.Fatal("redirect followed or no request")
	}
	if _, err := core.fetchNoraExit(base+"/oversize", trust); err == nil {
		t.Fatal("oversize accepted")
	}
	before := gets.Load()
	if _, err := core.FetchNoraExit(base + "/geoip"); err == nil {
		t.Fatal("untrusted cert accepted")
	}
	if gets.Load() != before {
		t.Fatal("request reached origin despite invalid certificate")
	}
	beforeConnect := connects.Load()
	for _, raw := range []string{"http://" + noraTestHost, "https://127.0.0.1/geoip", "https://user:pass@" + noraTestHost, "https://" + noraTestHost + ":8443/geoip", "https://" + noraTestHost + "/#bad"} {
		if _, err := core.fetchNoraExit(raw, trust); err == nil {
			t.Fatal("unsafe URL accepted")
		}
	}
	if connects.Load() != beforeConnect {
		t.Fatal("invalid URL dialed")
	}
	if err := core.StopLoop(); err != nil {
		t.Fatal(err)
	}
	if _, err := core.fetchNoraExit(base+"/geoip", trust); err == nil {
		t.Fatal("stopped instance accepted")
	}
	for _, primary := range []string{"direct", "missing"} {
		c := noraTestCore(t, port, primary)
		if _, err := c.fetchNoraExit(base+"/geoip", trust); err == nil {
			t.Fatal("missing/proxy-tagged direct accepted")
		}
		c.StopLoop()
	}
	if connects.Load() != beforeConnect {
		t.Fatal("invalid outbound dialed")
	}
}

func TestNoraExitStopCancelsActualRequest(t *testing.T) {
	cert, trust := noraTestTLS(t)
	entered := make(chan struct{})
	left := make(chan struct{})
	origin := httptest.NewUnstartedServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { close(entered); <-r.Context().Done(); close(left) }))
	origin.TLS = &tls.Config{Certificates: []tls.Certificate{cert}}
	origin.StartTLS()
	defer origin.Close()
	port, count := noraTestSOCKS(t, origin.Listener.Addr().String())
	core := noraTestCore(t, port, "socks")
	finished := make(chan error, 1)
	go func() { _, err := core.fetchNoraExit("https://"+noraTestHost+"/wait", trust); finished <- err }()
	ctx, cancel := context.WithTimeout(context.Background(), 4*time.Second)
	defer cancel()
	select {
	case <-entered:
	case <-ctx.Done():
		t.Fatal("proxy request never entered origin")
	}
	start := time.Now()
	if err := core.StopLoop(); err != nil {
		t.Fatal(err)
	}
	if time.Since(start) > 3*time.Second {
		t.Fatal("stop remained blocked")
	}
	select {
	case err := <-finished:
		if err == nil {
			t.Fatal("cancelled request succeeded")
		}
	case <-ctx.Done():
		t.Fatal("cancelled request did not return")
	}
	select {
	case <-left:
	case <-time.After(3 * time.Second):
		t.Fatal("origin did not observe closure")
	}
	if count.Load() != 1 {
		t.Fatal("unexpected repeated CONNECT")
	}
}
