use thiserror::Error;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ByteRange {
    pub start: u64,
    pub end: u64,
}

impl ByteRange {
    pub fn len(self) -> u64 {
        self.end - self.start + 1
    }

    pub fn is_empty(self) -> bool {
        false
    }
}

#[derive(Debug, Error, PartialEq, Eq)]
pub enum RangeError {
    #[error("only byte ranges are supported")]
    UnsupportedUnit,
    #[error("multiple ranges are not supported")]
    MultipleRanges,
    #[error("invalid range")]
    Invalid,
    #[error("range is not satisfiable")]
    Unsatisfiable,
}

pub fn parse_single_range(value: Option<&str>, size: u64) -> Result<ByteRange, RangeError> {
    if size == 0 {
        return Err(RangeError::Unsatisfiable);
    }
    let Some(value) = value else {
        return Ok(ByteRange {
            start: 0,
            end: size - 1,
        });
    };
    let value = value
        .strip_prefix("bytes=")
        .ok_or(RangeError::UnsupportedUnit)?;
    if value.contains(',') {
        return Err(RangeError::MultipleRanges);
    }
    let (start, end) = value.split_once('-').ok_or(RangeError::Invalid)?;
    match (start.is_empty(), end.is_empty()) {
        (false, false) => {
            let start = start.parse::<u64>().map_err(|_| RangeError::Invalid)?;
            let end = end.parse::<u64>().map_err(|_| RangeError::Invalid)?;
            if start >= size || start > end {
                return Err(RangeError::Unsatisfiable);
            }
            Ok(ByteRange {
                start,
                end: end.min(size - 1),
            })
        }
        (false, true) => {
            let start = start.parse::<u64>().map_err(|_| RangeError::Invalid)?;
            if start >= size {
                return Err(RangeError::Unsatisfiable);
            }
            Ok(ByteRange {
                start,
                end: size - 1,
            })
        }
        (true, false) => {
            let suffix = end.parse::<u64>().map_err(|_| RangeError::Invalid)?;
            if suffix == 0 {
                return Err(RangeError::Unsatisfiable);
            }
            Ok(ByteRange {
                start: size.saturating_sub(suffix),
                end: size - 1,
            })
        }
        (true, true) => Err(RangeError::Invalid),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn supports_full_explicit_open_and_suffix_ranges() {
        assert_eq!(
            parse_single_range(None, 100).unwrap(),
            ByteRange { start: 0, end: 99 }
        );
        assert_eq!(
            parse_single_range(Some("bytes=10-19"), 100).unwrap(),
            ByteRange { start: 10, end: 19 }
        );
        assert_eq!(
            parse_single_range(Some("bytes=90-"), 100).unwrap(),
            ByteRange { start: 90, end: 99 }
        );
        assert_eq!(
            parse_single_range(Some("bytes=-10"), 100).unwrap(),
            ByteRange { start: 90, end: 99 }
        );
    }

    #[test]
    fn rejects_invalid_and_out_of_bounds_ranges() {
        assert_eq!(
            parse_single_range(Some("bytes=100-101"), 100),
            Err(RangeError::Unsatisfiable)
        );
        assert_eq!(
            parse_single_range(Some("bytes=9-2"), 100),
            Err(RangeError::Unsatisfiable)
        );
        assert_eq!(
            parse_single_range(Some("items=0-1"), 100),
            Err(RangeError::UnsupportedUnit)
        );
    }
}
