package main

import (
	"bytes"
	"encoding/binary"
	"errors"
	"testing"
)

type mockCore struct {
	starts, closes     int
	startErr, closeErr error
}

func (m *mockCore) Start() error { m.starts++; return m.startErr }
func (m *mockCore) Close() error { m.closes++; return m.closeErr }

func frame(profile string, trail []byte) []byte {
	var b bytes.Buffer
	_ = binary.Write(&b, binary.LittleEndian, uint32(len(profile)))
	b.WriteString(profile)
	b.Write(trail)
	return b.Bytes()
}

func TestOwnedStartAndStop(t *testing.T) {
	m := &mockCore{}
	var status bytes.Buffer
	err := ownTunnel(bytes.NewReader(frame("{}", nil)), &status, func(profile []byte) (tunnelCore, error) {
		if string(profile) != "{}" {
			t.Fatal("incorrect profile frame")
		}
		return m, nil
	})
	if err != nil || m.starts != 1 || m.closes != 1 || status.String() != "ENGINE_STARTED\nENGINE_STOPPED\n" {
		t.Fatal("expected a single orderly shutdown")
	}
}

func TestFailureClosesWithoutClaimingSuccess(t *testing.T) {
	for _, tc := range []struct {
		m      *mockCore
		trail  []byte
		status string
	}{
		{&mockCore{startErr: errors.New("profile secret")}, nil, ""},
		{&mockCore{closeErr: errors.New("profile secret")}, nil, "ENGINE_STARTED\n"},
		{&mockCore{}, []byte{1}, "ENGINE_STARTED\n"},
	} {
		var status bytes.Buffer
		err := ownTunnel(bytes.NewReader(frame("{}", tc.trail)), &status, func([]byte) (tunnelCore, error) { return tc.m, nil })
		if err == nil || bytes.Contains([]byte(err.Error()), []byte("secret")) ||
			tc.m.starts != 1 || tc.m.closes != 1 || status.String() != tc.status {
			t.Fatal("start or stop failure was mishandled")
		}
	}
}

func TestRejectMalformedProfileBeforeCreatingCore(t *testing.T) {
	for _, input := range [][]byte{nil, frame("", nil), frame("[]", nil), frame("{", nil), frame("{}", nil)[:5]} {
		var status bytes.Buffer
		err := ownTunnel(bytes.NewReader(input), &status, func([]byte) (tunnelCore, error) {
			t.Fatal("invalid frame reached the engine")
			return nil, nil
		})
		if err == nil || status.Len() != 0 {
			t.Fatal("invalid frame must fail closed")
		}
	}
}
