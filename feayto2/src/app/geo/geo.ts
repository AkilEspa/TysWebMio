import { Component, OnInit } from '@angular/core';

@Component({
  imports: [],
  selector: 'app-geo',
  styleUrl: './geo.css',
  templateUrl: './geo.html',
})
export class geo implements OnInit {
  coordinates?: GeolocationPosition;
  ngOnInit(): void {
    let self = this
    if (navigator.geolocation) {
      navigator.geolocation.getCurrentPosition(
        (position) => {
          this.coordinates = position
          navigator.geolocation.watchPosition(
            function(position) {
              self.coordinates = position
            }
          )
        },
        (error) => {
          alert("Error" + error.message)
        }
      )
    }
  }

}
