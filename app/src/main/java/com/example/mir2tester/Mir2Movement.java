package com.example.mir2tester;

/** Touch-independent 8-way movement controller; coordinates follow classic 48x32 isometric tiles. */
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
    /** Convert screen-space joystick intent into isometric map-axis velocity. */
    public float getMapVelocityX(float speed){return (axisX+axisY)*0.5f*speed;}
    public float getMapVelocityY(float speed){return (axisY-axisX)*0.5f*speed;}
    public float getScreenVelocityX(float speed){return axisX*speed;}
    public float getScreenVelocityY(float speed){return axisY*speed;}
    public int tileDeltaX(){if(!active)return 0;return axisX>0.25f?1:axisX< -0.25f?-1:0;}
    public int tileDeltaY(){if(!active)return 0;return axisY>0.25f?1:axisY< -0.25f?-1:0;}
}