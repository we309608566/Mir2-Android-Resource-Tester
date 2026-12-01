package com.example.mir2tester;

/** Touch-independent joystick intent mapped to Delphi's eight discrete map directions. */
public final class Mir2Movement {
    public static final int NONE=-1;
    private float axisX,axisY;
    private boolean active;
    public void setVector(float dx,float dy,float radius){
        float len=(float)Math.hypot(dx,dy); if(radius<=0||len<radius*0.12f){axisX=axisY=0;active=false;return;}
        float scale=Math.min(1f,len/radius); axisX=dx/len*scale;axisY=dy/len*scale;active=true;
    }
    public void release(){axisX=axisY=0;active=false;}
    public boolean isActive(){return active;}
    public float getMagnitude(){return (float)Math.hypot(axisX,axisY);}
    /** Inner joystick travel is walking; outer ring engages the original-style run action. */
    public boolean isRunning(){return active && getMagnitude() >= 0.72f;}
    public float getSpeed(float walkSpeed,float runSpeed){return isRunning()?runSpeed:walkSpeed;}
    /** Eight directions: 0=N, 1=NE, 2=E, 3=SE, 4=S, 5=SW, 6=W, 7=NW. */
    public int direction(){if(!active)return NONE;double a=Math.atan2(axisY,axisX);int d=(int)Math.round(a/(Math.PI/4));return (d+2+8)%8;}
    /** Delphi GetNextPosXY / GetNextRunXY: walk advances one tile, run advances two. */
    public int stepTiles(){return isRunning()?2:1;}
    public int deltaX(){switch(direction()){case 1:case 2:case 3:return 1;case 5:case 6:case 7:return -1;default:return 0;}}
    public int deltaY(){switch(direction()){case 3:case 4:case 5:return 1;case 0:case 1:case 7:return -1;default:return 0;}}
}