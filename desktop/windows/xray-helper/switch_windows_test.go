//go:build windows

package main

import (
	"bufio"
	"bytes"
	"context"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	xnet "github.com/xtls/xray-core/common/net"
	"github.com/xtls/xray-core/common/session"
	"github.com/xtls/xray-core/core"
)

func TestTrialAnswer(t *testing.T) {
	if !hasAnswer([]byte(`{"Status":0,"Answer":[{"name":"example.com.","type":1,"data":"192.0.2.1"}]}`)) {
		t.Fatal("valid response rejected")
	}
	for _, bad := range []string{"{}", `{"Status":0}`, `{"Answer":[{"name":"example.com.","type":1,"data":"192.0.2.1"}]}`,
		`{"Status":0,"Answer":[{"name":"other.invalid","type":1,"data":"192.0.2.1"}]}`} {
		if hasAnswer([]byte(bad)) {
			t.Fatal("invalid trial accepted")
		}
	}
}

func TestSwitchFrames(t *testing.T) {
	p := &mockSwitch{}
	var replies bytes.Buffer
	one := append([]byte{'S'}, frame("{}", nil)...)
	both := append(one, one...)
	if err := ownTunnel(bytes.NewReader(frame("{}", both)), &replies, func([]byte) (tunnelCore, error) {
		return p, nil
	}); err != nil || replies.String() != "ENGINE_STARTED\nKEPT\nSWITCHED\nENGINE_STOPPED\n" || p.closes != 1 {
		t.Fatal("switch acknowledgements or shutdown changed")
	}
}

type mockSwitch struct {
	mockCore
	tries int
}

func (m *mockSwitch) switchProfile([]byte) (bool, error) {
	m.tries++
	return m.tries == 2, nil
}

// Two loopback VLESS peers forward to different markers. No external host,
// Windows adapter or live subscription participates in this test.
func TestCandidateIsolationAndCommit(t *testing.T) {
	const id = "11111111-1111-4111-8111-111111111111"
	makePeer := func(marker string) []byte {
		origin := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
			_, _ = io.WriteString(w, marker)
		}))
		t.Cleanup(origin.Close)
		socket, err := net.Listen("tcp4", "127.0.0.1:0")
		if err != nil {
			t.Fatal(err)
		}
		port := socket.Addr().(*net.TCPAddr).Port
		_ = socket.Close()
		server, err := core.StartInstance("json", []byte(fmt.Sprintf(`{
			"log":{"loglevel":"none"},
			"inbounds":[{"listen":"127.0.0.1","port":%d,"protocol":"vless","settings":{"decryption":"none","clients":[{"id":"%s"}]}}],
			"outbounds":[{"protocol":"freedom","settings":{"redirect":"%s","finalRules":[{"action":"allow","network":"tcp","ip":["127.0.0.1/32"],"port":"%d"},{"action":"block"}]}}]}`,
			port, id, origin.Listener.Addr(), origin.Listener.Addr().(*net.TCPAddr).Port)))
		if err != nil {
			t.Fatal("test peer did not start", err)
		}
		t.Cleanup(func() { _ = server.Close() })
		return []byte(fmt.Sprintf(`{"log":{"loglevel":"none"},"outbounds":[{"protocol":"vless","tag":"vpn","settings":{"vnext":[{"address":"127.0.0.1","port":%d,"users":[{"id":"%s","encryption":"none"}]}]}}]}`, port, id))
	}
	first, second := makePeer("one"), makePeer("two")
	engine, err := newCore(first)
	if err != nil {
		t.Fatal(err)
	}
	s, ok := engine.(*switchableCore)
	if !ok || s.Start() != nil {
		t.Fatal("could not initialize live route")
	}
	defer s.Close()
	request := func(trial bool) string {
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		if trial {
			ctx = session.SetForcedOutboundTagToContext(ctx, trialTag)
		}
		c, err := core.Dial(ctx, s.Instance, xnet.TCPDestination(xnet.ParseAddress("198.18.7.2"), 80))
		if err != nil {
			t.Fatal(err)
		}
		defer c.Close()
		if _, err := io.WriteString(c, "GET / HTTP/1.1\r\nHost: example.invalid\r\nConnection: close\r\n\r\n"); err != nil {
			t.Fatal(err)
		}
		response, err := http.ReadResponse(bufio.NewReader(c), nil)
		if err != nil {
			t.Fatal(err)
		}
		defer response.Body.Close()
		data, err := io.ReadAll(response.Body)
		if err != nil {
			t.Fatal(err)
		}
		return string(data)
	}
	if request(false) != "one" {
		t.Fatal("invalid initial path")
	}
	for _, accept := range []bool{false, true} {
		s.probe = func(*core.Instance) bool {
			if request(true) != "two" || request(false) != "one" {
				t.Fatal("trial escaped isolation")
			}
			return accept
		}
		changed, err := s.switchProfile(second)
		if err != nil || changed != accept || s.manager.GetHandler(trialTag) != nil {
			t.Fatal("wrong commit or leaked trial")
		}
		if request(false) != map[bool]string{false: "one", true: "two"}[accept] {
			t.Fatal("wrong traffic after switch")
		}
	}
}
