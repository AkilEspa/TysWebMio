import { Component } from '@angular/core';

@Component({
  imports: [],
  selector: 'app-pi',
  styleUrl: './pi.css',
  templateUrl: './pi.html',
})
export class Pi {
  tirarDardo() {
    let x =Math.random()
    let y =Math.random()
    if(Math.random() > 0.5) x = -x
    if(Math.random() > 0.5) y = -y
    
    x=300+x*300
    y=300+y*300
    let point = document.createElementNS("http://www.w3.org/2000/svg", "circle");
    point.setAttribute("cx", x.toString());
    point.setAttribute("cy", y.toString());
    point.setAttribute("r", "3");
    document.getElementById("diana")?.appendChild(point);
  }
}
