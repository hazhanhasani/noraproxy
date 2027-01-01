// SPDX-License-Identifier: LGPL-3.0-or-later
package libv2ray

import (
	"context"
	"crypto/tls"
	"crypto/x509"
	"errors"
	"io"
	"net"
	"net/http"
	"net/url"
	"regexp"
	"strings"
	"time"

	corenet "github.com/xtls/xray-core/common/net"
	"github.com/xtls/xray-core/common/session"
	core "github.com/xtls/xray-core/core"
	"github.com/xtls/xray-core/features/outbound"
)

const noraExitMaxBody = 64 * 1024

var noraExitHost = regexp.MustCompile(`^[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)+$`)

// NoraExitGeneration identifies the running native instance, or zero when stopped.
// This token is captured immediately after a genuine CoreController start.
func (x *CoreController) NoraExitGeneration() int64 {
	x.mu.Lock()
	defer x.mu.Unlock()
	if x.instance == nil {
		return 0
	}
	return x.noraExitGeneration
}

// FetchNoraExitOnce fetches only through the actual proxy of the specified
// active generation. A delayed or duplicate caller cannot probe a new instance.
func (x *CoreController) FetchNoraExitOnce(generation int64, rawURL string) (string, error) {
	return x.fetchNoraExitOnce(generation, rawURL, nil)
}

// Test-only trust injection is unexported; normal gomobile calls use system trust.
func (x *CoreController) fetchNoraExitOnce(generation int64, rawURL string, trust *tls.Config) (string, error) {
	u, err := url.Parse(rawURL)
	if err != nil || u.Scheme != "https" || u.User != nil || u.Fragment != "" || u.Opaque != "" ||
		u.Hostname() == "" || len(u.Hostname()) > 253 || !noraExitHost.MatchString(u.Hostname()) || net.ParseIP(u.Hostname()) != nil ||
		(u.Port() != "" && u.Port() != "443") || strings.HasSuffix(strings.ToLower(u.Hostname()), ".local") || strings.HasSuffix(strings.ToLower(u.Hostname()), ".localhost") {
		return "", errors.New("invalid exit endpoint")
	}
	x.mu.Lock()
	instance := x.instance
	if instance == nil || x.probeContext == nil || generation <= 0 || generation != x.noraExitGeneration || x.noraExitClaimed {
		x.mu.Unlock()
		return "", errors.New("exit unavailable while disconnected")
	}
	x.noraExitClaimed = true
	ctx, cancel := context.WithTimeout(x.probeContext, 8*time.Second)
	x.probes.Add(1)
	x.mu.Unlock()
	defer x.probes.Done()
	defer cancel()
	if !noraExitHasProxy(instance) {
		return "", errors.New("selected outbound is not a supported proxy")
	}

	tr := &http.Transport{
		TLSClientConfig: trust, TLSHandshakeTimeout: 5 * time.Second, ResponseHeaderTimeout: 5 * time.Second,
		DisableKeepAlives: true, DisableCompression: true,
		DialContext: func(_ context.Context, network, addr string) (net.Conn, error) {
			if err := ctx.Err(); err != nil {
				return nil, err
			}
			host, port, err := net.SplitHostPort(addr)
			if err != nil || network != "tcp" || !strings.EqualFold(host, u.Hostname()) || port != "443" {
				return nil, errors.New("unexpected exit destination")
			}
			dst, err := corenet.ParseDestination("tcp:" + addr)
			if err != nil {
				return nil, err
			}
			// The pinned dispatcher rejects a missing forced tag without falling
			// back to default routing. Use a fresh context for every dial.
			conn, err := core.Dial(session.SetForcedOutboundTagToContext(ctx, "proxy"), instance, dst)
			if err != nil {
				return nil, err
			}
			context.AfterFunc(ctx, func() { conn.Close() })
			return conn, nil
		},
	}
	defer tr.CloseIdleConnections()
	client := &http.Client{Transport: tr, CheckRedirect: func(_ *http.Request, _ []*http.Request) error { return http.ErrUseLastResponse }}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, u.String(), nil)
	if err != nil {
		return "", errors.New("invalid exit request")
	}
	req.Header.Set("Accept", "application/json")
	resp, err := client.Do(req)
	if err != nil {
		return "", noraExitRequestError(err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return "", errors.New("exit provider unavailable")
	}
	body, err := io.ReadAll(io.LimitReader(resp.Body, noraExitMaxBody+1))
	if err != nil || len(body) > noraExitMaxBody {
		return "", errors.New("invalid exit response size")
	}
	if ctx.Err() != nil {
		return "", ctx.Err()
	}
	return string(body), nil
}

func noraExitHasProxy(instance *core.Instance) bool {
	manager, ok := instance.GetFeature(outbound.ManagerType()).(outbound.Manager)
	if !ok || manager == nil {
		return false
	}
	handler := manager.GetHandler("proxy")
	if handler == nil {
		return false
	}
	settings := handler.ProxySettings()
	if settings == nil {
		return false
	}
	switch settings.Type {
	case "xray.proxy.vless.outbound.Config", "xray.proxy.vmess.outbound.Config", "xray.proxy.trojan.ClientConfig",
		"xray.proxy.shadowsocks.ClientConfig", "xray.proxy.socks.ClientConfig", "xray.proxy.http.ClientConfig",
		"xray.proxy.wireguard.DeviceConfig", "xray.proxy.hysteria.ClientConfig":
		return true
	}
	return false
}

// Keep provider and user addresses out of errors; expose only fixed categories
// sufficient to distinguish transport from actual certificate verification.
func noraExitRequestError(err error) error {
	var cert *tls.CertificateVerificationError
	var unknown x509.UnknownAuthorityError
	var hostname x509.HostnameError
	var record tls.RecordHeaderError
	var network net.Error
	switch {
	case errors.Is(err, context.Canceled):
		return errors.New("exit request cancelled")
	case errors.Is(err, context.DeadlineExceeded):
		return errors.New("exit request deadline")
	case errors.As(err, &cert) || errors.As(err, &unknown) || errors.As(err, &hostname):
		return errors.New("exit TLS certificate verification failed")
	case errors.As(err, &record):
		return errors.New("exit TLS record failed")
	case errors.Is(err, io.EOF) || errors.Is(err, io.ErrUnexpectedEOF):
		return errors.New("exit transport closed before response")
	case errors.As(err, &network) && network.Timeout():
		return errors.New("exit transport timeout")
	default:
		return errors.New("exit request transport failed")
	}
}
