// Package main implements the Nora Windows helper's inherited-pipe lifecycle.
// A child neither needs a listening management port nor receives profile data in argv.
package main

import (
	"bytes"
	"encoding/binary"
	"encoding/json"
	"errors"
	"io"
)

const maxConfig = 64 << 10

type tunnelCore interface {
	Start() error
	Close() error
}

type factory func([]byte) (tunnelCore, error)

func ownTunnel(input io.Reader, status io.Writer, create factory) error {
	var size uint32
	if err := binary.Read(input, binary.LittleEndian, &size); err != nil || size == 0 || size > maxConfig {
		return errors.New("invalid profile frame")
	}
	profile := make([]byte, size)
	defer clear(profile)
	if _, err := io.ReadFull(input, profile); err != nil ||
		!bytes.HasPrefix(bytes.TrimSpace(profile), []byte("{")) || !json.Valid(profile) {
		return errors.New("invalid profile content")
	}

	engine, err := create(profile)
	if err != nil {
		return errors.New("configuration rejected")
	}
	clear(profile)
	// Ensure Close is called even after partially failed Start or a broken status pipe.
	defer func() {
		if engine != nil {
			_ = engine.Close()
		}
	}()
	if err := engine.Start(); err != nil {
		return errors.New("engine start failed")
	}
	if _, err := io.WriteString(status, "ENGINE_STARTED\n"); err != nil {
		return errors.New("controller disconnected")
	}
	// EOF still means stop. The only other allowed message is one bounded
	// switch frame on an Xray session with a live route.
	var command [1]byte
	for {
		n, err := io.ReadFull(input, command[:])
		if n == 0 && err == io.EOF {
			break
		}
		live, ok := engine.(interface{ switchProfile([]byte) (bool, error) })
		if err != nil || command[0] != 'S' || !ok {
			return errors.New("invalid session command")
		}
		if err := binary.Read(input, binary.LittleEndian, &size); err != nil || size == 0 || size > maxConfig {
			return errors.New("invalid switch size")
		}
		next := make([]byte, size)
		if _, err := io.ReadFull(input, next); err != nil || !json.Valid(next) {
			clear(next)
			return errors.New("invalid switch frame")
		}
		switched, err := live.switchProfile(next)
		clear(next)
		if err != nil {
			return errors.New("route change failed")
		}
		marker := "KEPT\n"
		if switched {
			marker = "SWITCHED\n"
		}
		if _, err := io.WriteString(status, marker); err != nil {
			return errors.New("controller disconnected")
		}
	}
	toClose := engine
	engine = nil
	if err := toClose.Close(); err != nil {
		return errors.New("engine shutdown unconfirmed")
	}
	_, err = io.WriteString(status, "ENGINE_STOPPED\n")
	return err
}
