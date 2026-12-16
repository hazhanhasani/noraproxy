//go:build windows

package main

import (
	"bytes"
	"fmt"
	"os"

	"github.com/xtls/xray-core/core"
	_ "github.com/xtls/xray-core/main/distro/all"
)

func newCore(profile []byte) (tunnelCore, error) {
	config, err := core.LoadConfig("json", bytes.NewReader(profile))
	if err != nil {
		return nil, err
	}
	return core.New(config)
}

func main() {
	// No elevation or registry changes here; the app/service must own that boundary.
	// Never print raw core errors, which can include server and profile details.
	if err := ownTunnel(os.Stdin, os.Stdout, newCore); err != nil {
		fmt.Fprintln(os.Stderr, err.Error())
		os.Exit(1)
	}
}
