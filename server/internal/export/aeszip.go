package export

import (
	"archive/zip"
	"bytes"
	"compress/flate"
	"crypto/aes"
	"crypto/cipher"
	"crypto/hmac"
	"crypto/pbkdf2"
	"crypto/rand"
	"crypto/sha1" //nolint:gosec // WinZip AES is defined with HMAC-SHA1 and PBKDF2-SHA1; it is the format other programs read.
	"encoding/binary"
	"errors"
	"io"
	"os"
	"time"
)

// A password-protected export is an ordinary zip whose files are encrypted with WinZip AES-256 (AE-2), the
// form 7-Zip, WinZip, Keka and most other archive programs open with the password. Only the contents are
// encrypted: the file names stay readable, which the page that asks for the password says plainly.

// MinPassword is the shortest password an export accepts, the same as the recovery kit's.
const MinPassword = 12

// Limits for reading an archive back in, so a hostile or damaged one cannot fill memory.
const (
	MaxArchiveFiles       = 5000
	MaxArchiveFile  int64 = 64 << 20
	MaxArchiveTotal int64 = 512 << 20
)

// ErrTooBig is answered for an archive over the limits above.
var ErrTooBig = errors.New("This archive is larger than FamLogic will read.")

// ErrPassword is returned when an export password is too short.
var ErrPassword = errors.New("Use a password of at least 12 characters, or none.")

const (
	aesMethod    = 99     // zip method for "this file is AES encrypted"
	aesExtraID   = 0x9901 // the extra field that says how
	aesSaltLen   = 16     // AES-256
	aesKeyLen    = 32
	aesAuthLen   = 10
	aesIterCount = 1000 // fixed by the format
)

// addEncrypted writes one file into the zip, deflated or stored and then encrypted with the password.
// The plain bytes are read from src and the number read is returned. Temporary files hold the in-between
// stages, so a large photo is never all in memory.
func addEncrypted(zw *zip.Writer, name string, method uint16, modified time.Time, src io.Reader, password string) (int64, error) {
	stage, err := os.CreateTemp("", "famlogic-export-stage-*")
	if err != nil {
		return 0, err
	}
	defer os.Remove(stage.Name())
	defer stage.Close()
	var plainLen int64
	if method == zip.Deflate {
		fw, err := flate.NewWriter(stage, flate.DefaultCompression)
		if err != nil {
			return 0, err
		}
		if plainLen, err = io.Copy(fw, src); err != nil {
			return 0, err
		}
		if err := fw.Close(); err != nil {
			return 0, err
		}
	} else if plainLen, err = io.Copy(stage, src); err != nil {
		return 0, err
	}
	size, err := stage.Seek(0, io.SeekCurrent)
	if err != nil {
		return 0, err
	}
	if _, err := stage.Seek(0, io.SeekStart); err != nil {
		return 0, err
	}

	salt := make([]byte, aesSaltLen)
	if _, err := rand.Read(salt); err != nil {
		return 0, err
	}
	derived, err := pbkdf2.Key(sha1.New, password, salt, aesIterCount, 2*aesKeyLen+2)
	if err != nil {
		return 0, err
	}
	encKey, macKey, verify := derived[:aesKeyLen], derived[aesKeyLen:2*aesKeyLen], derived[2*aesKeyLen:]
	block, err := aes.NewCipher(encKey)
	if err != nil {
		return 0, err
	}

	extra := make([]byte, 11)
	binary.LittleEndian.PutUint16(extra[0:], aesExtraID)
	binary.LittleEndian.PutUint16(extra[2:], 7)
	binary.LittleEndian.PutUint16(extra[4:], 2) // AE-2: no CRC is stored
	extra[6], extra[7] = 'A', 'E'
	extra[8] = 3 // 256-bit
	binary.LittleEndian.PutUint16(extra[9:], method)
	w, err := zw.CreateRaw(&zip.FileHeader{
		Name:               name,
		Method:             aesMethod,
		Flags:              0x1,
		ReaderVersion:      51,
		Modified:           modified,
		Extra:              extra,
		CRC32:              0,
		CompressedSize64:   uint64(aesSaltLen + 2 + size + aesAuthLen),
		UncompressedSize64: uint64(plainLen),
	})
	if err != nil {
		return 0, err
	}
	if _, err := w.Write(salt); err != nil {
		return 0, err
	}
	if _, err := w.Write(verify); err != nil {
		return 0, err
	}
	mac := hmac.New(sha1.New, macKey)
	ctr := newLECounter(block)
	out := io.MultiWriter(w, mac)
	buf := make([]byte, 32*1024)
	for {
		n, rerr := stage.Read(buf)
		if n > 0 {
			ctr.XORKeyStream(buf[:n], buf[:n])
			if _, err := out.Write(buf[:n]); err != nil {
				return 0, err
			}
		}
		if rerr == io.EOF {
			break
		}
		if rerr != nil {
			return 0, rerr
		}
	}
	if _, err := w.Write(mac.Sum(nil)[:aesAuthLen]); err != nil {
		return 0, err
	}
	return plainLen, nil
}

// leCounter is AES in counter mode the way WinZip defines it: the counter starts at 1, is little-endian, and
// runs over the whole file rather than the standard big-endian counter.
type leCounter struct {
	block   cipher.Block
	counter [16]byte
	stream  [16]byte
	used    int
}

func newLECounter(b cipher.Block) *leCounter {
	c := &leCounter{block: b, used: 16}
	c.counter[0] = 1
	return c
}

func (c *leCounter) XORKeyStream(dst, src []byte) {
	for i := range src {
		if c.used == 16 {
			c.block.Encrypt(c.stream[:], c.counter[:])
			for j := 0; j < 16; j++ { // little-endian increment
				c.counter[j]++
				if c.counter[j] != 0 {
					break
				}
			}
			c.used = 0
		}
		dst[i] = src[i] ^ c.stream[c.used]
		c.used++
	}
}

// ErrWrongPassword is returned when an archive does not open with the password given.
var ErrWrongPassword = errors.New("That password does not open this archive.")

// ReadLocked opens a password-protected export made by this server (or a plain one) and returns every file by
// name. A wrong password, or a file that has been changed, is an error; nothing is returned in part.
func ReadLocked(data []byte, password string) (map[string][]byte, error) {
	zr, err := zip.NewReader(bytes.NewReader(data), int64(len(data)))
	if err != nil {
		return nil, err
	}
	if len(zr.File) > MaxArchiveFiles {
		return nil, ErrTooBig
	}
	out := map[string][]byte{}
	var total int64
	for _, f := range zr.File {
		if int64(f.UncompressedSize64) > MaxArchiveFile || total+int64(f.UncompressedSize64) > MaxArchiveTotal {
			return nil, ErrTooBig
		}
		total += int64(f.UncompressedSize64)
		if f.Method != aesMethod {
			rc, err := f.Open()
			if err != nil {
				return nil, err
			}
			b, err := io.ReadAll(io.LimitReader(rc, MaxArchiveFile+1))
			rc.Close()
			if err != nil {
				return nil, err
			}
			if int64(len(b)) > MaxArchiveFile {
				return nil, ErrTooBig
			}
			out[f.Name] = b
			continue
		}
		raw, err := f.OpenRaw()
		if err != nil {
			return nil, err
		}
		all, err := io.ReadAll(raw)
		if err != nil || len(all) < aesSaltLen+2+aesAuthLen || len(f.Extra) < 11 || binary.LittleEndian.Uint16(f.Extra[0:]) != aesExtraID || f.Extra[8] != 3 {
			return nil, errors.New("This archive is damaged.")
		}
		salt, rest := all[:aesSaltLen], all[aesSaltLen:]
		verify, rest := rest[:2], rest[2:]
		body, auth := rest[:len(rest)-aesAuthLen], rest[len(rest)-aesAuthLen:]
		derived, err := pbkdf2.Key(sha1.New, password, salt, aesIterCount, 2*aesKeyLen+2)
		if err != nil {
			return nil, err
		}
		if !bytes.Equal(derived[2*aesKeyLen:], verify) {
			return nil, ErrWrongPassword
		}
		mac := hmac.New(sha1.New, derived[aesKeyLen:2*aesKeyLen])
		mac.Write(body)
		if !hmac.Equal(mac.Sum(nil)[:aesAuthLen], auth) {
			return nil, errors.New("This archive is damaged.")
		}
		block, err := aes.NewCipher(derived[:aesKeyLen])
		if err != nil {
			return nil, err
		}
		plain := make([]byte, len(body))
		newLECounter(block).XORKeyStream(plain, body)
		if binary.LittleEndian.Uint16(f.Extra[9:]) == zip.Deflate {
			if plain, err = io.ReadAll(io.LimitReader(flate.NewReader(bytes.NewReader(plain)), MaxArchiveFile+1)); err != nil {
				return nil, errors.New("This archive is damaged.")
			}
			if int64(len(plain)) > MaxArchiveFile {
				return nil, ErrTooBig
			}
		}
		out[f.Name] = plain
	}
	return out, nil
}
