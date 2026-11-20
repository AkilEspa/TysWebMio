import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Pi } from './pi';

describe('Pi', () => {
  let component: Pi;
  let fixture: ComponentFixture<Pi>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Pi],
    }).compileComponents();

    fixture = TestBed.createComponent(Pi);
    component = fixture.componentInstance;
    await fixture.whenStable();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
