import { Component, ElementRef, EventEmitter, Input, Output, ViewChild, signal } from '@angular/core';

@Component({
  selector: 'app-firma-canvas',
  standalone: true,
  template: `
    <canvas #canvas width="560" height="200" aria-label="Recuadro para dibujar tu firma"
      (pointerdown)="begin($event)" (pointermove)="draw($event)" (pointerup)="finish($event)"
      (pointercancel)="finish($event)" (lostpointercapture)="finish($event)">
      Este navegador necesita soporte de canvas para registrar la firma.
    </canvas>
    <button type="button" [disabled]="disabled || !hasInk()" (click)="clear()">Borrar firma</button>
  `,
  styles: `
    canvas {
      display: block;
      box-sizing: content-box;
      width: calc(100% - 2px);
      max-width: 560px;
      height: auto;
      border: 1px solid #81998b;
      border-radius: 8px;
      background: #fff;
      touch-action: none;
      cursor: crosshair;
    }
    button { margin-top: 8px; padding: 6px 12px; font: inherit; }
  `,
})
export class FirmaCanvas {
  @Input() disabled = false;
  @Output() readonly firmaChange = new EventEmitter<string>();
  @ViewChild('canvas', { static: true }) private canvas!: ElementRef<HTMLCanvasElement>;
  readonly hasInk = signal(false);
  private pointerId?: number;
  private last?: { x: number; y: number };

  begin(event: PointerEvent): void {
    if (this.disabled || !event.isPrimary || event.button !== 0 || this.pointerId !== undefined) return;
    const canvas = this.canvas.nativeElement;
    canvas.setPointerCapture(event.pointerId);
    this.pointerId = event.pointerId;
    this.last = this.position(event);
  }

  draw(event: PointerEvent): void {
    if (this.disabled || this.pointerId !== event.pointerId || !this.last) return;
    const context = this.canvas.nativeElement.getContext('2d');
    const point = this.position(event);
    if (!context || Math.hypot(point.x - this.last.x, point.y - this.last.y) < 1) return;
    context.strokeStyle = '#203b35';
    context.lineWidth = 3.5;
    context.lineCap = 'round';
    context.beginPath();
    context.moveTo(this.last.x, this.last.y);
    context.lineTo(point.x, point.y);
    context.stroke();
    this.hasInk.set(true);
    this.last = point;
  }

  finish(event: PointerEvent): void {
    if (this.pointerId !== event.pointerId) return;
    this.draw(event);
    this.pointerId = undefined;
    this.last = undefined;
    if (this.hasInk()) this.firmaChange.emit(this.canvas.nativeElement.toDataURL('image/png').split(',')[1]);
  }

  clear(): void {
    const canvas = this.canvas.nativeElement;
    canvas.getContext('2d')?.clearRect(0, 0, canvas.width, canvas.height);
    this.hasInk.set(false);
    this.firmaChange.emit('');
  }

  private position(event: PointerEvent) {
    const canvas = this.canvas.nativeElement;
    const bounds = canvas.getBoundingClientRect();
    return {
      x: (event.clientX - bounds.left - canvas.clientLeft) * canvas.width / canvas.clientWidth,
      y: (event.clientY - bounds.top - canvas.clientTop) * canvas.height / canvas.clientHeight,
    };
  }
}
