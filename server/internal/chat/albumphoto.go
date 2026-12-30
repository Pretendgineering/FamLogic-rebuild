package chat

import (
	"context"
	"io"
	"strings"

	"github.com/pretendgineering/famlogic/server/internal/blobs"
	"github.com/pretendgineering/famlogic/server/internal/records"
)

// OpenOwnPicture opens a picture on a message the person sent themselves, so they can deliberately put a copy in an
// album (IDEA-066). Only the sender may: a participant who did not send the picture gets "not allowed", and someone who
// cannot read the message at all gets "not found", the same as for any attachment. A deleted message, or a file that is
// not a picture, is not offered. Nothing is copied here; the caller decides.
func (s *Service) OpenOwnPicture(ctx context.Context, a records.Actor, messageID, fileID string) (blobs.Blob, io.ReadCloser, error) {
	if s.Files == nil {
		return blobs.Blob{}, nil, ErrNotFound
	}
	if err := s.need(ctx, a, "view"); err != nil {
		return blobs.Blob{}, nil, err
	}
	r, me, _, err := s.readable(ctx, a, messageID)
	if err != nil {
		return blobs.Blob{}, nil, err
	}
	if r.deleted != "" || r.kind != MsgMessage {
		return blobs.Blob{}, nil, ErrNotFound
	}
	if r.sender != me.id {
		return blobs.Blob{}, nil, ErrNotAllowed
	}
	b, rc, err := s.OpenAttachment(ctx, a, messageID, fileID)
	if err != nil {
		return blobs.Blob{}, nil, err
	}
	if !strings.HasPrefix(b.ContentType, "image/") {
		rc.Close()
		return blobs.Blob{}, nil, ErrBad
	}
	return b, rc, nil
}
