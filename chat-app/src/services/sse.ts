/** One Server-Sent Event. */
export interface SseEvent {
  readonly event: string;
  readonly data: string;
}

/**
 * Incremental Server-Sent Events parser (WHATWG event-stream format).
 * Feed arbitrary text chunks; complete events are returned as they finish.
 */
export class SseParser {
  private buffer = '';
  private eventName = '';
  private dataLines: string[] = [];

  push(chunk: string): SseEvent[] {
    this.buffer += chunk;
    const events: SseEvent[] = [];
    let newline = this.nextLineBreak();
    while (newline !== -1) {
      const line = this.buffer.slice(0, newline);
      const skip = this.buffer[newline] === '\r' && this.buffer[newline + 1] === '\n' ? 2 : 1;
      this.buffer = this.buffer.slice(newline + skip);
      const event = this.processLine(line);
      if (event) events.push(event);
      newline = this.nextLineBreak();
    }
    return events;
  }

  /** Flush a final event that was not terminated by a blank line. */
  end(): SseEvent[] {
    const events = this.buffer.length > 0 ? this.push('\n') : [];
    const last = this.dispatch();
    return last ? [...events, last] : events;
  }

  private nextLineBreak(): number {
    const lf = this.buffer.indexOf('\n');
    const cr = this.buffer.indexOf('\r');
    if (cr === -1) return lf;
    // A trailing lone \r may be the first half of \r\n: wait for more input.
    if (cr === this.buffer.length - 1) return lf;
    if (lf === -1) return cr;
    return Math.min(cr, lf);
  }

  private processLine(line: string): SseEvent | null {
    if (line === '') return this.dispatch();
    if (line.startsWith(':')) return null;
    const colon = line.indexOf(':');
    const field = colon === -1 ? line : line.slice(0, colon);
    let value = colon === -1 ? '' : line.slice(colon + 1);
    if (value.startsWith(' ')) value = value.slice(1);
    if (field === 'event') this.eventName = value;
    else if (field === 'data') this.dataLines.push(value);
    return null;
  }

  private dispatch(): SseEvent | null {
    if (this.dataLines.length === 0) {
      this.eventName = '';
      return null;
    }
    const event: SseEvent = { event: this.eventName || 'message', data: this.dataLines.join('\n') };
    this.eventName = '';
    this.dataLines = [];
    return event;
  }
}
