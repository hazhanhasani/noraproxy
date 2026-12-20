//go:build windows

package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"io"
	"net"
	"net/http"
	"strings"
	"sync"
	"time"

	"github.com/xtls/xray-core/common"
	xnet "github.com/xtls/xray-core/common/net"
	"github.com/xtls/xray-core/common/serial"
	"github.com/xtls/xray-core/common/session"
	"github.com/xtls/xray-core/core"
	"github.com/xtls/xray-core/features/outbound"
	"github.com/xtls/xray-core/transport"
)

// Keep the TUN, WFP policy and default route installed. Only the handler
// behind "vpn" changes. The broker supplies a freshly validated outbound.
type generation struct {
	handler outbound.Handler
	ctx     context.Context
	cancel  context.CancelFunc
	users   sync.WaitGroup
}

func newGeneration(h outbound.Handler) *generation {
	ctx, cancel := context.WithCancel(context.Background())
	return &generation{handler: h, ctx: ctx, cancel: cancel}
}

func (g *generation) retire() {
	g.cancel()
	go func() {
		g.users.Wait()
		_ = g.handler.Close()
	}()
}

type vpnRoute struct {
	mu      sync.Mutex
	current *generation
}

func (r *vpnRoute) Tag() string { return "vpn" }
func (r *vpnRoute) Start() error {
	return r.current.handler.Start()
}
func (r *vpnRoute) Close() error {
	r.mu.Lock()
	g := r.current
	r.current = nil
	r.mu.Unlock()
	if g != nil {
		g.retire()
	}
	return nil
}
func (r *vpnRoute) SenderSettings() *serial.TypedMessage {
	r.mu.Lock()
	defer r.mu.Unlock()
	if r.current == nil {
		return nil
	}
	return r.current.handler.SenderSettings()
}
func (r *vpnRoute) ProxySettings() *serial.TypedMessage {
	r.mu.Lock()
	defer r.mu.Unlock()
	if r.current == nil {
		return nil
	}
	return r.current.handler.ProxySettings()
}

func (r *vpnRoute) Dispatch(ctx context.Context, link *transport.Link) {
	r.mu.Lock()
	g := r.current
	if g != nil {
		g.users.Add(1)
	}
	r.mu.Unlock()
	if g == nil {
		common.Interrupt(link.Reader)
		common.Interrupt(link.Writer)
		return
	}
	defer g.users.Done()
	child, cancel := context.WithCancel(ctx)
	defer cancel()
	stop := context.AfterFunc(g.ctx, cancel)
	defer stop()
	g.handler.Dispatch(child, link)
}

type switchableCore struct {
	*core.Instance
	manager outbound.Manager
	route   *vpnRoute
	probe   func(*core.Instance) bool
}

func attachRoute(instance *core.Instance) (tunnelCore, error) {
	manager := instance.GetFeature(outbound.ManagerType()).(outbound.Manager)
	initial := manager.GetHandler("vpn")
	if initial == nil || initial != manager.GetDefaultHandler() {
		return instance, nil
	}
	ctx := context.Background()
	route := &vpnRoute{current: newGeneration(initial)}
	if err := manager.RemoveHandler(ctx, "vpn"); err != nil {
		_ = instance.Close()
		return nil, err
	}
	if err := manager.AddHandler(ctx, route); err != nil {
		_ = route.Close()
		_ = instance.Close()
		return nil, err
	}
	return &switchableCore{instance, manager, route, checkCandidate}, nil
}

const trialTag = "nora-candidate"

func (s *switchableCore) switchProfile(data []byte) (bool, error) {
	config, err := core.LoadConfig("json", bytes.NewReader(data))
	if err != nil || len(config.Outbound) != 1 || config.Outbound[0].Tag != "vpn" {
		return false, nil
	}
	// The initial inbounds, DNS, policy and routing rules are never replaced.
	candidate := config.Outbound[0]
	candidate.Tag = trialTag
	ctx := context.Background()
	if err := core.AddOutboundHandler(s.Instance, candidate); err != nil {
		if h := s.manager.GetHandler(trialTag); h != nil {
			if err := s.manager.RemoveHandler(ctx, trialTag); err != nil {
				return false, err
			}
			_ = h.Close()
		}
		return false, nil
	}
	handler := s.manager.GetHandler(trialTag)
	if handler == nil {
		return false, errors.New("missing candidate")
	}
	ok := s.probe(s.Instance)
	if err := s.manager.RemoveHandler(ctx, trialTag); err != nil {
		return false, err
	}
	if !ok {
		_ = handler.Close()
		return false, nil
	}
	s.route.mu.Lock()
	prior := s.route.current
	s.route.current = newGeneration(handler)
	s.route.mu.Unlock()
	prior.retire()
	return true, nil
}

// A fresh TLS request through the trial handler must succeed. No proxy lookup,
// redirects, fallback handler, resolver lookup or request to a user-supplied URL.
func checkCandidate(instance *core.Instance) bool {
	ctx, cancel := context.WithTimeout(context.Background(), 7*time.Second)
	defer cancel()
	target := xnet.TCPDestination(xnet.ParseAddress("1.1.1.1"), 443)
	tr := &http.Transport{
		DisableKeepAlives: true, DisableCompression: true, MaxResponseHeaderBytes: 16384,
		DialContext: func(_ context.Context, _, _ string) (net.Conn, error) {
			return core.Dial(session.SetForcedOutboundTagToContext(ctx, trialTag), instance, target)
		},
	}
	defer tr.CloseIdleConnections()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet,
		"https://cloudflare-dns.com/dns-query?name=example.com&type=A", nil)
	if err != nil {
		return false
	}
	req.Header.Set("Accept", "application/dns-json")
	res, err := tr.RoundTrip(req)
	if err != nil {
		return false
	}
	defer res.Body.Close()
	if res.StatusCode != http.StatusOK {
		return false
	}
	data, err := io.ReadAll(io.LimitReader(res.Body, 16385))
	return err == nil && len(data) <= 16384 && hasAnswer(data)
}

func hasAnswer(data []byte) bool {
	var response struct {
		Status *int
		Answer []struct {
			Name string
			Type int
			Data string
		}
	}
	if json.Unmarshal(data, &response) != nil || response.Status == nil || *response.Status != 0 {
		return false
	}
	for _, a := range response.Answer {
		if a.Type == 1 && strings.EqualFold(strings.TrimSuffix(a.Name, "."), "example.com") && net.ParseIP(a.Data).To4() != nil {
			return true
		}
	}
	return false
}
