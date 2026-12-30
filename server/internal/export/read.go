package export

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"path"
	"sort"
	"strings"
)

// Archive is an export read back in and checked whole. Nothing here writes anywhere: it is the first step of
// importing on another server, and it refuses a damaged, changed or oversized archive outright.
type Archive struct {
	Made      string
	Modules   []string
	Counts    map[string]int
	Encrypted bool
	Files     map[string][]byte // checked against the manifest; every path is plain and relative
}

var errNotExport = errors.New("This is not a FamLogic export.")
var errChanged = errors.New("This archive does not match its checksums, so it was changed or damaged.")

// Open reads an export archive (password when it was locked), checks every file against manifest.json and refuses
// the whole archive on the first problem. A file name that is absolute, climbs out with "..", uses a backslash or
// repeats is refused, so what is read can never name a place outside the archive.
func Open(data []byte, password string) (*Archive, error) {
	files, err := ReadLocked(data, password)
	if err != nil {
		return nil, err
	}
	for name := range files {
		if name == "" || strings.HasPrefix(name, "/") || strings.Contains(name, "\\") || strings.Contains(name, "\x00") || path.Clean(name) != name || name == ".." || strings.HasPrefix(name, "../") {
			return nil, errors.New("This archive has a file name FamLogic will not read.")
		}
	}
	raw, ok := files["manifest.json"]
	if !ok {
		return nil, errNotExport
	}
	var man struct {
		Format    string         `json:"format"`
		Version   int            `json:"version"`
		Made      string         `json:"made"`
		Modules   []string       `json:"modules"`
		Counts    map[string]int `json:"counts"`
		Encrypted bool           `json:"encrypted"`
		Files     []fileEntry    `json:"files"`
	}
	if json.Unmarshal(raw, &man) != nil || man.Format != "famlogic-export" || man.Version != 1 {
		return nil, errNotExport
	}
	listed := map[string]bool{}
	for _, f := range man.Files {
		body, ok := files[f.Path]
		if !ok || listed[f.Path] {
			return nil, errChanged
		}
		sum := sha256.Sum256(body)
		if hex.EncodeToString(sum[:]) != f.SHA256 || len(body) != f.Size {
			return nil, errChanged
		}
		listed[f.Path] = true
	}
	for name := range files {
		if name != "manifest.json" && !listed[name] {
			return nil, errChanged // a file the manifest does not know about was added
		}
	}
	sort.Strings(man.Modules)
	return &Archive{Made: man.Made, Modules: man.Modules, Counts: man.Counts, Encrypted: man.Encrypted, Files: files}, nil
}
