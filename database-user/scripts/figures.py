from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
out=Path('docs/figures');out.mkdir(parents=True,exist_ok=True); green='#125C51'; ink='#163E39'; blue='#325774'; gold='#864700'; pale='#E8F3EE'; muted='#465E58'
def font(px,b=False):return ImageFont.truetype('C:/Windows/Fonts/msyh'+('bd' if b else '')+'.ttc',px)
def init(w,h):
 global im,d
 im=Image.new('RGB',(w,h),'white');d=ImageDraw.Draw(im)
def txt(x,y,t,size=30,c=ink,b=False,a='mm'):
 d.text((x,y),t,font=font(size,b),fill=c,anchor=a)
def line(points,col=muted,width=4):d.line(points,fill=col,width=width,joint='curve')
def dash(x1,y,x2):
 for x in range(x1,x2,22):line([(x,y),(min(x+12,x2),y)],blue,3)
 line([(x2-18,y-10),(x2,y),(x2-18,y+10)],blue,3)
def box(x,y,w,h,col=green,fill='white',radius=16):d.rounded_rectangle((x,y,x+w,y+h),radius,fill=fill,outline=col,width=4)
def actor(x,y,t):
 d.ellipse((x-25,y-98,x+25,y-48),outline=ink,width=5);line([(x,y-48),(x,y+30)],ink,5);line([(x-50,y-20),(x+50,y-20)],ink,5);line([(x-40,y+80),(x,y+30),(x+40,y+80)],ink,5);txt(x,y+120,t,32,ink,True)
init(1800,1440);box(285,10,1220,1410,green,'#F7FAF8',22);txt(895,63,'银发暖诊 · 复诊协同系统',39,green,True)
actor(118,705,'就诊人');actor(1650,520,'预约服务');actor(1650,1005,'通知服务')
rows=[('01 登录与退出','校验账号状态'),('02 维护个人资料','校验资料与版本'),('03 管理家属','核验家属归属'),('04 授予或撤销通知权限','核验归属与版本'),('05 核对并确认通知','复核授权与日程'),('06 收集复诊意图','识别服务边界'),('07 查询并确认预约','复查号源与冲突'),('08 管理预约与日程','核对改期或取消'),('09 生成事项卡','汇总各项结果')]
for i in range(9):
 y=165+i*143;line([(170,685),(340,y)],'#829D93',3)
for i,j in [(6,520),(7,520),(4,1005),(8,1005)]:line([(1450,165+i*143),(1598,j-20)],'#829D93',3)
for i,(l,r) in enumerate(rows):
 y=165+i*143;d.ellipse((340,y-53,905,y+53),fill=pale,outline=green,width=4);txt(622,y,'UC-'+l,30,ink,True)
 d.ellipse((1100,y-53,1450,y+53),fill='white',outline=blue,width=3);txt(1275,y,r,29,blue)
 dash(905,y,1100);txt(1002,y-26,'«include»',24,blue)
im.save(out/'use-cases.png')
init(1800,1430)
def entity(x,y,w,name,lines,ref=False):
 color=blue if ref else green
 h=79+len(lines)*48; box(x,y,w,h,color,'white');d.rounded_rectangle((x,y,x+w,y+74),14,fill=color);d.rectangle((x,y+50,x+w,y+74),fill=color);txt(x+w/2,y+36,name,30,'white',True)
 for k,t in enumerate(lines):txt(x+22,y+101+48*k,t,27,ink,False,'lm')
 return h
def rel(points,labels,logical=False):
 for (x,y),(a,b) in zip(points,points[1:]):
  if logical:
   dist=max(abs(x-a),abs(y-b));
   for i in range(0,dist,23):line([(x+(a-x)*v/dist,y+(b-y)*v/dist) for v in (i,min(i+13,dist))],blue,3)
  else:line([(x,y),(a,b)],muted,4)
 for x,y,t in labels:txt(x,y,t,26,blue if logical else green,True)
entity(30,50,460,'app_user  用户',['PK  id','name, phone','password_hash','enabled, version'])
entity(655,50,500,'family_member  家属',['PK  id     FK  user_id','relation, name, phone','notify_allowed, deleted','version'])
entity(655,530,500,'notification_receipt',['PK  id     FK  user_id¹','FK  family_id, schedule_id','UQ  confirm_id','status'])
entity(30,530,460,'care_schedule  日程',['PK  id     FK  user_id','UQ  appointment_no','visit_date, visit_time','departure, accompany','remind, active'])
entity(1300,530,470,'care_material  材料',['PK  id','FK  schedule_id','item_name'])
entity(30,1080,460,'appointment  预约',['PK  id     UQ  appointment_no','user_id, slot_id','UQ  confirm_id, status'],True)
entity(655,1080,500,'slot  号源',['PK  id     department_id','hospital_id, slot_date','capacity, booked'],True)
entity(1300,1080,470,'department  科室',['PK  id','hospital_id, name','location, description'],True)
entity(1300,50,470,'hospital  医院',['PK  id','name, alias, level','address, phone'],True)
rel([(490,183),(655,183)],[(517,152,'1'),(605,152,'0..*')]);rel([(250,321),(250,530)],[(220,362,'1'),(200,490,'0..*')]);rel([(905,321),(905,530)],[(875,362,'1'),(855,490,'0..*')]);rel([(490,660),(655,660)],[(515,630,'1'),(605,630,'0..*')]);rel([(370,849),(370,940),(1515,940),(1515,753)],[(340,880,'1'),(1463,792,'0..*')]);rel([(160,849),(160,1080)],[(98,884,'0..1'),(136,1044,'1')],True);rel([(490,1193),(655,1193)],[(545,1163,'0..*'),(625,1163,'1')],True);rel([(1155,1193),(1300,1193)],[(1204,1163,'0..*'),(1272,1163,'1')],True);rel([(1670,273),(1670,396),(1785,396),(1785,1000),(1670,1000),(1670,1080)],[(1635,307,'1'),(1618,1038,'0..*')],True)
rel([(30,190),(10,190),(10,1193),(30,1193)],[],True)
txt(900,1370,'绿色：本模块实体      蓝色：预约组实体      实线：库内外键      虚线：跨表逻辑关联',30,muted)
im.save(out/'er.png')
