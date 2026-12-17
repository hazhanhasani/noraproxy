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
	// EOF is the only orderly shutdown request. Parent death also closes the pipe.
	// Any additional input is a protocol violation, not a second profile or a command.
	var stop [1]byte
	n, err := io.ReadFull(input, stop[:])
	if n != 0 || err != io.EOF {
		return errors.New("invalid shutdown frame")
	}
	toClose := engine
	engine = nil
	if err := toClose.Close(); err != nil {
		return errors.New("engine shutdown unconfirmed")
	}
	_, err = io.WriteString(status, "ENGINE_STOPPED\n")
	return err
}
